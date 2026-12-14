package de.maxhenkel.voicechat.voice.server;

import de.maxhenkel.voicechat.Voicechat;
import de.maxhenkel.voicechat.debug.CooldownTimer;
import de.maxhenkel.voicechat.debug.VoicechatUncaughtExceptionHandler;
import de.maxhenkel.voicechat.intercompatibility.CommonCompatibilityManager;
import de.maxhenkel.voicechat.net.NetManager;
import de.maxhenkel.voicechat.net.Packet;
import de.maxhenkel.voicechat.net.ScreenShareConfigPacket;
import de.maxhenkel.voicechat.net.ScreenShareControlPacket;
import de.maxhenkel.voicechat.net.ScreenShareFeedbackPacket;
import de.maxhenkel.voicechat.net.ScreenShareHelloPacket;
import de.maxhenkel.voicechat.net.ScreenShareStreamPacket;
import de.maxhenkel.voicechat.net.ScreenShareSubscribePacket;
import de.maxhenkel.voicechat.permission.PermissionManager;
import de.maxhenkel.voicechat.voice.common.NetworkMessage;
import de.maxhenkel.voicechat.voice.common.PlayerState;
import de.maxhenkel.voicechat.voice.common.ScreenFramePacket;
import de.maxhenkel.voicechat.voice.common.ScreenRelayPacket;
import de.maxhenkel.voicechat.voice.common.Utils;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class ScreenShareManager {

    public static final int PROTOCOL_VERSION = 1;
    private static final long KEYFRAME_REQUEST_INTERVAL_MILLIS = 500L;
    private static final double INGRESS_TOLERANCE = 1.25D;
    private static final long BITS_PER_BYTE = 8L;

    private final Server server;
    private final ScreenShareRegistry registry;
    private final BlockingQueue<UdpPacket> packetQueue;
    private final Map<UUID, ByteBudget> ingressBudgets;
    private final Map<UUID, Long> lastKeyframeRequests;
    private final RelayThread relayThread;

    public ScreenShareManager(Server server) {
        this.server = server;
        this.registry = new ScreenShareRegistry();
        this.packetQueue = new LinkedBlockingQueue<>(Voicechat.SERVER_CONFIG.screenSharePacketQueueSize.get());
        this.ingressBudgets = new ConcurrentHashMap<>();
        this.lastKeyframeRequests = new ConcurrentHashMap<>();

        NetManager netManager = CommonCompatibilityManager.INSTANCE.getNetManager();
        netManager.screenShareHelloChannel.setServerListener(this::onHello);
        netManager.screenShareControlChannel.setServerListener(this::onControl);
        netManager.screenShareSubscribeChannel.setServerListener(this::onSubscribe);
        netManager.screenShareFeedbackChannel.setServerListener(this::onFeedback);

        this.relayThread = new RelayThread();
        this.relayThread.start();
    }

    public void queuePacket(UdpPacket packet) {
        if (!packetQueue.offer(packet)) {
            CooldownTimer.run("screen_share_queue_full", () -> {
                Voicechat.LOGGER.warn("Screen share packet queue is full ({} packets) - dropping frames", packetQueue.size());
            });
        }
    }

    private void onHello(ServerPlayer player, ScreenShareHelloPacket packet) {
        if (packet.getProtocolVersion() != PROTOCOL_VERSION) {
            return;
        }
        registry.setCapable(player.getUUID(), true);
        sendConfig(player);
        UUID group = lookupGroup(player.getUUID());
        if (group != null) {
            sendStreamsOfGroup(player, group);
        }
    }

    private void sendConfig(ServerPlayer player) {
        NetManager.sendToClient(player, new ScreenShareConfigPacket(
                isEnabled(),
                hasPermission(player),
                Voicechat.SERVER_CONFIG.screenShareMaxWidth.get(),
                Voicechat.SERVER_CONFIG.screenShareMaxHeight.get(),
                Voicechat.SERVER_CONFIG.screenShareMaxFps.get(),
                Voicechat.SERVER_CONFIG.screenShareMaxBitrateKbps.get()
        ));
    }

    private void onControl(ServerPlayer player, ScreenShareControlPacket packet) {
        UUID owner = player.getUUID();
        if (!registry.isCapable(owner)) {
            return;
        }
        switch (packet.getAction()) {
            case START -> startStream(player, packet);
            case UPDATE -> {
                if (canShare(player) == ScreenShareStreamPacket.EndReason.NONE) {
                    registry.update(owner, clampWidth(packet.getWidth()), clampHeight(packet.getHeight()), clampFps(packet.getFps())).ifPresent(this::broadcastStream);
                }
            }
            case STOP -> endStream(owner, ScreenShareStreamPacket.EndReason.STOPPED);
            case PAUSE -> registry.setPaused(owner, true).ifPresent(this::broadcastStream);
            case RESUME -> registry.setPaused(owner, false).ifPresent(stream -> {
                broadcastStream(stream);
                requestKeyframe(owner);
            });
        }
    }

    private void startStream(ServerPlayer player, ScreenShareControlPacket packet) {
        UUID owner = player.getUUID();
        ScreenShareStreamPacket.EndReason denial = canShare(player);
        if (denial != ScreenShareStreamPacket.EndReason.NONE) {
            NetManager.sendToClient(player, ScreenShareStreamPacket.ended(owner, denial));
            return;
        }
        ScreenShareRegistry.StartResult result = registry.start(
                owner,
                lookupGroup(owner),
                clampWidth(packet.getWidth()),
                clampHeight(packet.getHeight()),
                clampFps(packet.getFps()),
                Voicechat.SERVER_CONFIG.screenShareMaxStreamsPerGroup.get()
        );
        if (!result.isSuccess()) {
            NetManager.sendToClient(player, ScreenShareStreamPacket.ended(owner, mapFailure(result.failure())));
            return;
        }
        ingressBudgets.put(owner, new ByteBudget(maxIngressBytesPerSecond(), INGRESS_BURST_SECONDS));
        broadcastStream(result.stream());
    }

    private ScreenShareStreamPacket.EndReason canShare(ServerPlayer player) {
        if (!isEnabled()) {
            return ScreenShareStreamPacket.EndReason.DISABLED;
        }
        if (!hasPermission(player)) {
            return ScreenShareStreamPacket.EndReason.NO_PERMISSION;
        }
        if (server.getConnection(player.getUUID()) == null) {
            return ScreenShareStreamPacket.EndReason.NOT_CONNECTED;
        }
        if (lookupGroup(player.getUUID()) == null) {
            return ScreenShareStreamPacket.EndReason.NOT_IN_GROUP;
        }
        return ScreenShareStreamPacket.EndReason.NONE;
    }

    private static ScreenShareStreamPacket.EndReason mapFailure(@Nullable ScreenShareRegistry.StartFailure failure) {
        if (failure == null) {
            return ScreenShareStreamPacket.EndReason.NONE;
        }
        return switch (failure) {
            case NOT_CAPABLE -> ScreenShareStreamPacket.EndReason.DISABLED;
            case NOT_IN_GROUP -> ScreenShareStreamPacket.EndReason.NOT_IN_GROUP;
            case GROUP_LIMIT -> ScreenShareStreamPacket.EndReason.GROUP_LIMIT;
        };
    }

    private void onSubscribe(ServerPlayer player, ScreenShareSubscribePacket packet) {
        UUID viewer = player.getUUID();
        UUID owner = packet.getOwner();
        if (owner == null) {
            registry.unsubscribe(viewer);
            return;
        }
        if (!isEnabled() || !hasPermission(player) || !registry.subscribe(viewer, lookupGroup(viewer), owner)) {
            registry.unsubscribe(viewer);
            NetManager.sendToClient(player, ScreenShareStreamPacket.ended(owner, ScreenShareStreamPacket.EndReason.NOT_IN_GROUP));
            return;
        }
        requestKeyframe(owner);
    }

    private void onFeedback(ServerPlayer player, ScreenShareFeedbackPacket packet) {
        UUID owner = packet.getOwner();
        if (owner == null || !registry.isSubscribed(player.getUUID(), owner)) {
            return;
        }
        ServerPlayer ownerPlayer = server.getServer().getPlayerList().getPlayer(owner);
        if (ownerPlayer == null) {
            return;
        }
        boolean keyframe = packet.isKeyframeRequested() && allowKeyframeRequest(owner);
        if (packet.getLossPermille() <= 0 && !keyframe) {
            return;
        }
        NetManager.sendToClient(ownerPlayer, new ScreenShareFeedbackPacket(owner, packet.getLossPermille(), keyframe));
    }

    private void requestKeyframe(UUID owner) {
        lastKeyframeRequests.put(owner, Utils.getMilliseconds());
        ServerPlayer ownerPlayer = server.getServer().getPlayerList().getPlayer(owner);
        if (ownerPlayer != null) {
            NetManager.sendToClient(ownerPlayer, new ScreenShareFeedbackPacket(owner, 0, true));
        }
    }

    private boolean allowKeyframeRequest(UUID owner) {
        long now = Utils.getMilliseconds();
        Long last = lastKeyframeRequests.get(owner);
        if (last != null && now - last < KEYFRAME_REQUEST_INTERVAL_MILLIS) {
            return false;
        }
        lastKeyframeRequests.put(owner, now);
        return true;
    }

    public void onGroupChanged(ServerPlayer player, @Nullable UUID oldGroup, @Nullable UUID newGroup) {
        if (Objects.equals(oldGroup, newGroup)) {
            return;
        }
        UUID uuid = player.getUUID();
        registry.unsubscribe(uuid);
        endStream(uuid, ScreenShareStreamPacket.EndReason.LEFT_GROUP);
        if (oldGroup != null && registry.isCapable(uuid)) {
            for (ScreenShareRegistry.Stream stream : registry.getStreamsInGroup(oldGroup)) {
                NetManager.sendToClient(player, ScreenShareStreamPacket.ended(stream.owner(), ScreenShareStreamPacket.EndReason.LEFT_GROUP));
            }
        }
        if (newGroup != null && registry.isCapable(uuid)) {
            sendStreamsOfGroup(player, newGroup);
        }
    }

    public void onPlayerLoggedOut(UUID uuid) {
        registry.removePlayer(uuid).ifPresent(stream -> notifyEnded(stream, ScreenShareStreamPacket.EndReason.DISCONNECTED));
        ingressBudgets.remove(uuid);
        lastKeyframeRequests.remove(uuid);
    }

    public void onVoicechatDisconnected(UUID uuid) {
        registry.unsubscribe(uuid);
        endStream(uuid, ScreenShareStreamPacket.EndReason.DISCONNECTED);
    }

    public void pollPermissions() {
        boolean enabled = isEnabled();
        for (ScreenShareRegistry.Stream stream : new ArrayList<>(registry.getStreams())) {
            ServerPlayer player = server.getServer().getPlayerList().getPlayer(stream.owner());
            if (!enabled) {
                endStream(stream.owner(), ScreenShareStreamPacket.EndReason.DISABLED);
            } else if (player == null) {
                endStream(stream.owner(), ScreenShareStreamPacket.EndReason.DISCONNECTED);
            } else if (!hasPermission(player)) {
                endStream(stream.owner(), ScreenShareStreamPacket.EndReason.NO_PERMISSION);
            }
        }
        for (UUID viewer : registry.getViewers()) {
            ServerPlayer player = server.getServer().getPlayerList().getPlayer(viewer);
            if (player == null || !enabled || !hasPermission(player)) {
                registry.unsubscribe(viewer);
            }
        }
    }

    private void endStream(UUID owner, ScreenShareStreamPacket.EndReason reason) {
        registry.end(owner).ifPresent(stream -> notifyEnded(stream, reason));
        ingressBudgets.remove(owner);
    }

    private void notifyEnded(ScreenShareRegistry.Stream stream, ScreenShareStreamPacket.EndReason reason) {
        ScreenShareStreamPacket packet = ScreenShareStreamPacket.ended(stream.owner(), reason);
        sendToGroup(stream.group(), packet);
        if (!stream.group().equals(lookupGroup(stream.owner()))) {
            ServerPlayer owner = server.getServer().getPlayerList().getPlayer(stream.owner());
            if (owner != null) {
                NetManager.sendToClient(owner, packet);
            }
        }
    }

    private void broadcastStream(ScreenShareRegistry.Stream stream) {
        sendToGroup(stream.group(), toPacket(stream));
    }

    private void sendStreamsOfGroup(ServerPlayer player, UUID group) {
        for (ScreenShareRegistry.Stream stream : registry.getStreamsInGroup(group)) {
            if (!stream.owner().equals(player.getUUID())) {
                NetManager.sendToClient(player, toPacket(stream));
            }
        }
    }

    private static ScreenShareStreamPacket toPacket(ScreenShareRegistry.Stream stream) {
        ScreenShareStreamPacket.Status status = stream.paused() ? ScreenShareStreamPacket.Status.PAUSED : ScreenShareStreamPacket.Status.ACTIVE;
        return new ScreenShareStreamPacket(stream.owner(), status, stream.width(), stream.height(), stream.fps(), ScreenShareStreamPacket.EndReason.NONE);
    }

    private void sendToGroup(UUID group, Packet<?> packet) {
        for (PlayerState state : server.getPlayerStateManager().getStates()) {
            if (!group.equals(state.getGroup()) || !registry.isCapable(state.getUuid())) {
                continue;
            }
            ServerPlayer player = server.getServer().getPlayerList().getPlayer(state.getUuid());
            if (player != null) {
                NetManager.sendToClient(player, packet);
            }
        }
    }

    @Nullable
    private UUID lookupGroup(UUID player) {
        PlayerState state = server.getPlayerStateManager().getState(player);
        if (state == null || state.isDisconnected()) {
            return null;
        }
        return state.getGroup();
    }

    private static boolean isEnabled() {
        return Voicechat.SERVER_CONFIG.screenShareEnabled.get() && Voicechat.SERVER_CONFIG.groupsEnabled.get();
    }

    private static boolean hasPermission(ServerPlayer player) {
        return PermissionManager.INSTANCE.SCREENSHARE_PERMISSION.hasPermission(player);
    }

    private static int clampWidth(int width) {
        return Math.clamp(width, 1, Voicechat.SERVER_CONFIG.screenShareMaxWidth.get());
    }

    private static int clampHeight(int height) {
        return Math.clamp(height, 1, Voicechat.SERVER_CONFIG.screenShareMaxHeight.get());
    }

    private static int clampFps(int fps) {
        return Math.clamp(fps, 1, Voicechat.SERVER_CONFIG.screenShareMaxFps.get());
    }

    private static final double INGRESS_BURST_SECONDS = 4D;

    private static long maxIngressBytesPerSecond() {
        return (long) (Voicechat.SERVER_CONFIG.screenShareMaxBitrateKbps.get() * 1000L / BITS_PER_BYTE * INGRESS_TOLERANCE);
    }

    private static long maxEgressBytesPerSecond() {
        return Voicechat.SERVER_CONFIG.screenShareMaxTotalEgressMbps.get() * 1_000_000L / BITS_PER_BYTE;
    }

    public ScreenShareRegistry getRegistry() {
        return registry;
    }

    public void close() {
        relayThread.close();
        registry.clear();
        packetQueue.clear();
        ingressBudgets.clear();
        lastKeyframeRequests.clear();
    }

    private class RelayThread extends Thread {

        private volatile boolean running;
        private final ByteBudget egressBudget;
        private final List<UUID> recipients;

        public RelayThread() {
            running = true;
            egressBudget = new ByteBudget(maxEgressBytesPerSecond());
            recipients = new ArrayList<>();
            setDaemon(true);
            setName("VoiceChatScreenShareThread");
            setPriority(Thread.NORM_PRIORITY - 1);
            setUncaughtExceptionHandler(new VoicechatUncaughtExceptionHandler());
        }

        @Override
        public void run() {
            while (running) {
                try {
                    UdpPacket udpPacket = packetQueue.poll(100, TimeUnit.MILLISECONDS);
                    if (udpPacket != null) {
                        process(udpPacket);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (Exception e) {
                    CooldownTimer.run("screen_share_relay_error", () -> {
                        Voicechat.LOGGER.error("Screen share relay error", e);
                    });
                }
            }
        }

        private void process(UdpPacket udpPacket) throws Exception {
            NetworkMessage message = NetworkMessage.readPacketServer(udpPacket, server, NetworkMessage.SCREEN_MAGIC_BYTE);
            if (message == null || Utils.getMilliseconds() - message.getTimestamp() > message.getTTL()) {
                return;
            }
            if (!(message.getPacket() instanceof ScreenFramePacket frame) || !frame.isValid()) {
                return;
            }
            ClientConnection sender = server.getSender(message);
            if (sender == null) {
                return;
            }
            UUID owner = sender.getPlayerUUID();
            ByteBudget ingress = ingressBudgets.get(owner);
            if (ingress == null) {
                return;
            }
            ingress.setBytesPerSecond(maxIngressBytesPerSecond());
            if (!ingress.tryConsume(udpPacket.getData().length)) {
                return;
            }
            relay(owner, frame);
        }

        private void relay(UUID owner, ScreenFramePacket frame) {
            recipients.clear();
            if (registry.forEachRecipient(owner, ScreenShareManager.this::lookupGroup, recipients::add) == 0) {
                return;
            }
            egressBudget.setBytesPerSecond(maxEgressBytesPerSecond());
            byte[] plain = new NetworkMessage(new ScreenRelayPacket(owner, frame)).encode();
            for (UUID viewer : recipients) {
                ClientConnection connection = server.getConnection(viewer);
                if (connection == null) {
                    continue;
                }
                try {
                    byte[] data = NetworkMessage.frame(NetworkMessage.SCREEN_MAGIC_BYTE, connection.getConnectionSecret().getSecret().encrypt(plain));
                    if (!egressBudget.tryConsume(data.length)) {
                        CooldownTimer.run("screen_share_egress_limit", () -> {
                            Voicechat.LOGGER.warn("Screen share egress limit reached - dropping frames");
                        });
                        return;
                    }
                    server.getSocket().send(data, connection.getAddress());
                } catch (Exception e) {
                    CooldownTimer.run("screen_share_send_failed", () -> {
                        Voicechat.LOGGER.warn("Failed to send screen share packet to {}", viewer);
                    });
                }
            }
        }

        public void close() {
            running = false;
            interrupt();
        }
    }

}
