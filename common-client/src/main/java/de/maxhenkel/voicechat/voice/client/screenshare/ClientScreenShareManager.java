package de.maxhenkel.voicechat.voice.client.screenshare;

import de.maxhenkel.voicechat.Voicechat;
import de.maxhenkel.voicechat.VoicechatClient;
import de.maxhenkel.voicechat.intercompatibility.CommonCompatibilityManager;
import de.maxhenkel.voicechat.net.ClientServerNetManager;
import de.maxhenkel.voicechat.net.NetManager;
import de.maxhenkel.voicechat.net.ScreenShareConfigPacket;
import de.maxhenkel.voicechat.net.ScreenShareControlPacket;
import de.maxhenkel.voicechat.net.ScreenShareFeedbackPacket;
import de.maxhenkel.voicechat.net.ScreenShareHelloPacket;
import de.maxhenkel.voicechat.net.ScreenShareStreamPacket;
import de.maxhenkel.voicechat.net.ScreenShareSubscribePacket;
import de.maxhenkel.voicechat.voice.client.ClientManager;
import de.maxhenkel.voicechat.voice.client.ClientVoicechat;
import de.maxhenkel.voicechat.voice.client.ClientVoicechatConnection;
import de.maxhenkel.voicechat.voice.client.screenshare.capture.CaptureException;
import de.maxhenkel.voicechat.voice.common.PlayerState;
import de.maxhenkel.voicechat.voice.common.ScreenRelayPacket;
import de.maxhenkel.voicechat.voice.server.ScreenShareManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ClientScreenShareManager {

    private static final SystemToast.SystemToastId TOAST_ID = new SystemToast.SystemToastId(4000L);
    private static final int FEEDBACK_INTERVAL_TICKS = 40;

    private final Minecraft minecraft;
    private final Map<UUID, RemoteStream> streams;
    @Nullable
    private volatile ScreenShareConfigPacket config;
    @Nullable
    private volatile ScreenShareViewer viewer;
    @Nullable
    private ScreenSharingSession session;
    @Nullable
    private ScreenSharingSession startingSession;
    @Nullable
    private ScreenShareStreamPacket.Status ownStatus;
    private ScreenCaptureSource source;
    private int displayIndex;
    @Nullable
    private Rectangle region;
    private int tickCounter;

    public ClientScreenShareManager() {
        this.minecraft = Minecraft.getInstance();
        this.streams = new ConcurrentHashMap<>();
        this.source = ScreenCaptureSource.DISPLAY;

        NetManager netManager = CommonCompatibilityManager.INSTANCE.getNetManager();
        ClientServerNetManager.setClientListener(netManager.screenShareConfigChannel, (player, packet) -> onConfig(packet));
        ClientServerNetManager.setClientListener(netManager.screenShareStreamChannel, (player, packet) -> onStream(packet));
        ClientServerNetManager.setClientListener(netManager.screenShareFeedbackChannel, (player, packet) -> onFeedback(packet));
    }

    public void sendHello() {
        ClientServerNetManager.sendToServer(new ScreenShareHelloPacket(ScreenShareManager.PROTOCOL_VERSION));
    }

    private void onConfig(ScreenShareConfigPacket packet) {
        config = packet;
        if (!packet.isEnabled() || !packet.isPermitted()) {
            stopSession();
            ownStatus = null;
        }
    }

    private void onStream(ScreenShareStreamPacket packet) {
        UUID self = minecraft.player == null ? null : minecraft.player.getUUID();
        if (packet.getOwner().equals(self)) {
            onOwnStream(packet);
            return;
        }
        if (packet.getStatus() == ScreenShareStreamPacket.Status.ENDED) {
            RemoteStream removed = streams.remove(packet.getOwner());
            ScreenShareViewer currentViewer = viewer;
            if (currentViewer != null && currentViewer.getOwner().equals(packet.getOwner())) {
                closeViewer();
            }
            if (removed != null) {
                notify(Component.translatable("message.voicechat.screen_share.stopped", getName(packet.getOwner())));
            }
            return;
        }
        RemoteStream previous = streams.put(packet.getOwner(), new RemoteStream(packet.getOwner(), packet.getStatus(), packet.getWidth(), packet.getHeight(), packet.getFps()));
        if (previous == null) {
            notify(Component.translatable("message.voicechat.screen_share.started", getName(packet.getOwner())));
        }
    }

    private void onOwnStream(ScreenShareStreamPacket packet) {
        if (packet.getStatus() != ScreenShareStreamPacket.Status.ENDED) {
            ownStatus = packet.getStatus();
            return;
        }
        boolean wasSharing = ownStatus != null || session != null;
        stopSession();
        ownStatus = null;
        if (packet.getReason() != ScreenShareStreamPacket.EndReason.STOPPED && wasSharing) {
            notify(Component.translatable("message.voicechat.screen_share.own_ended", getReasonComponent(packet.getReason())));
        }
    }

    private void onFeedback(ScreenShareFeedbackPacket packet) {
        ScreenSharingSession currentSession = session;
        if (currentSession != null) {
            currentSession.onFeedback(packet.getLossPermille(), packet.isKeyframeRequested());
        }
    }

    public void onRelayPacket(ScreenRelayPacket packet) {
        ScreenShareViewer currentViewer = viewer;
        if (currentViewer != null && currentViewer.getOwner().equals(packet.getOwner())) {
            currentViewer.offer(packet.getFrame());
        }
    }

    public void tick() {
        ScreenSharingSession currentSession = session;
        if (currentSession != null) {
            Exception failure = currentSession.pollFailure();
            if (failure != null || !currentSession.isRunning()) {
                stopSharing();
                if (failure instanceof CaptureException captureException) {
                    notify(Component.translatable(captureException.getTranslationKey(), captureException.getArguments()));
                } else if (failure != null) {
                    notify(Component.translatable("message.voicechat.screen_share.capture_failed", String.valueOf(failure.getMessage())));
                }
            }
        }
        if (++tickCounter < FEEDBACK_INTERVAL_TICKS) {
            return;
        }
        tickCounter = 0;
        ScreenShareViewer currentViewer = viewer;
        if (currentViewer == null) {
            return;
        }
        int loss = currentViewer.pollLossPermille();
        boolean keyframe = currentViewer.pollKeyframeRequest();
        if (loss > 0 || keyframe) {
            ClientServerNetManager.sendToServer(new ScreenShareFeedbackPacket(currentViewer.getOwner(), loss, keyframe));
        }
    }

    @Nullable
    public Component getStartBlocker() {
        ScreenShareConfigPacket currentConfig = config;
        if (currentConfig == null) {
            return Component.translatable("message.voicechat.screen_share.server_unsupported");
        }
        if (!currentConfig.isEnabled()) {
            return Component.translatable("message.voicechat.screen_share.disabled");
        }
        if (!currentConfig.isPermitted()) {
            return Component.translatable("message.voicechat.screen_share.no_permission");
        }
        if (ClientManager.getPlayerStateManager().getGroupID() == null) {
            return Component.translatable("message.voicechat.screen_share.not_in_group");
        }
        ClientVoicechat client = ClientManager.getClient();
        if (client == null || client.getConnection() == null || !client.getConnection().isInitialized()) {
            return Component.translatable("message.voicechat.screen_share.not_connected");
        }
        return ScreenCapture.getUnsupportedReason(source);
    }

    public boolean startSharing() {
        Component blocker = getStartBlocker();
        ScreenShareConfigPacket currentConfig = config;
        if (blocker != null || currentConfig == null) {
            if (blocker != null) {
                notify(blocker);
            }
            return false;
        }
        stopSession();
        ScreenShareQuality quality = VoicechatClient.CLIENT_CONFIG.screenShareQuality.get();
        int maxWidth = Math.min(quality.getWidth(), currentConfig.getMaxWidth());
        int maxHeight = Math.min(quality.getHeight(), currentConfig.getMaxHeight());
        int fps = Math.min(quality.getFps(), currentConfig.getMaxFps());
        int bitrate = Math.min(quality.getBitrateKbps(), currentConfig.getMaxBitrateKbps());
        ScreenSharingSession newSession = new ScreenSharingSession(source, displayIndex, region, (width, height) -> minecraft.execute(() -> onCaptureStarted(width, height, fps, bitrate)), ClientScreenShareManager::currentConnection, maxWidth, maxHeight, fps, bitrate, quality.getJpegQuality());
        session = newSession;
        startingSession = newSession;
        newSession.start();
        return true;
    }

    private void onCaptureStarted(int width, int height, int fps, int bitrate) {
        ScreenSharingSession currentSession = session;
        if (currentSession == null || currentSession != startingSession) {
            return;
        }
        startingSession = null;
        ownStatus = currentSession.isPaused() ? ScreenShareStreamPacket.Status.PAUSED : ScreenShareStreamPacket.Status.ACTIVE;
        ClientServerNetManager.sendToServer(new ScreenShareControlPacket(ScreenShareControlPacket.Action.START, width, height, fps));
        if (currentSession.isPaused()) {
            ClientServerNetManager.sendToServer(new ScreenShareControlPacket(ScreenShareControlPacket.Action.PAUSE, 0, 0, 0));
        }
        Voicechat.LOGGER.info("Started screen share ({}x{} at {} fps, {} kbps)", width, height, fps, bitrate);
    }

    public boolean isStarting() {
        return startingSession != null;
    }

    @Nullable
    private static ClientVoicechatConnection currentConnection() {
        ClientVoicechat client = ClientManager.getClient();
        return client == null ? null : client.getConnection();
    }

    public void stopSharing() {
        if (session == null && ownStatus == null) {
            return;
        }
        stopSession();
        ownStatus = null;
        ClientServerNetManager.sendToServer(new ScreenShareControlPacket(ScreenShareControlPacket.Action.STOP, 0, 0, 0));
    }

    public void setPaused(boolean paused) {
        ScreenSharingSession currentSession = session;
        if (currentSession == null) {
            return;
        }
        currentSession.setPaused(paused);
        if (startingSession == currentSession) {
            return;
        }
        ownStatus = paused ? ScreenShareStreamPacket.Status.PAUSED : ScreenShareStreamPacket.Status.ACTIVE;
        ClientServerNetManager.sendToServer(new ScreenShareControlPacket(paused ? ScreenShareControlPacket.Action.PAUSE : ScreenShareControlPacket.Action.RESUME, 0, 0, 0));
    }

    private void stopSession() {
        startingSession = null;
        if (session != null) {
            session.close();
            session.getPreview().close();
            session = null;
        }
    }

    public void watch(UUID owner) {
        ScreenShareConfigPacket currentConfig = config;
        if (currentConfig == null || !streams.containsKey(owner)) {
            return;
        }
        ScreenShareViewer currentViewer = viewer;
        if (currentViewer != null && currentViewer.getOwner().equals(owner)) {
            return;
        }
        closeViewer();
        viewer = new ScreenShareViewer(owner, currentConfig.getMaxWidth(), currentConfig.getMaxHeight());
        ClientServerNetManager.sendToServer(new ScreenShareSubscribePacket(owner));
    }

    public void stopWatching() {
        if (viewer == null) {
            return;
        }
        closeViewer();
        ClientServerNetManager.sendToServer(new ScreenShareSubscribePacket(null));
    }

    private void closeViewer() {
        ScreenShareViewer currentViewer = viewer;
        viewer = null;
        if (currentViewer != null) {
            currentViewer.close();
        }
    }

    public void reset() {
        stopSession();
        closeViewer();
        ownStatus = null;
        streams.clear();
        config = null;
    }

    private void notify(Component message) {
        minecraft.gui.toastManager().addToast(new SystemToast(TOAST_ID, Component.translatable("gui.voicechat.screen_share.title"), message));
    }

    public static Component getName(UUID player) {
        PlayerState state = ClientManager.getPlayerStateManager().getState(player);
        return Component.literal(state == null ? player.toString() : state.getName());
    }

    public static Component getReasonComponent(ScreenShareStreamPacket.EndReason reason) {
        return Component.translatable("message.voicechat.screen_share.reason." + reason.name().toLowerCase());
    }

    public List<RemoteStream> getStreams() {
        List<RemoteStream> list = new ArrayList<>(streams.values());
        list.sort((first, second) -> getName(first.owner()).getString().compareToIgnoreCase(getName(second.owner()).getString()));
        return list;
    }

    public boolean isSharing(UUID player) {
        if (ownStatus != null && minecraft.player != null && minecraft.player.getUUID().equals(player)) {
            return true;
        }
        return streams.containsKey(player);
    }

    @Nullable
    public ScreenShareViewer getViewer() {
        return viewer;
    }

    @Nullable
    public ScreenShareStreamPacket.Status getOwnStatus() {
        return ownStatus;
    }

    @Nullable
    public ScreenSharingSession getSession() {
        return session;
    }

    public boolean isAvailable() {
        ScreenShareConfigPacket currentConfig = config;
        return currentConfig != null && currentConfig.isEnabled();
    }

    public ScreenCaptureSource getSource() {
        return source;
    }

    public void setSource(ScreenCaptureSource source) {
        this.source = source;
    }

    public int getDisplayIndex() {
        return displayIndex;
    }

    public void setDisplayIndex(int displayIndex) {
        this.displayIndex = Math.max(0, displayIndex);
    }

    @Nullable
    public Rectangle getRegion() {
        return region == null ? null : new Rectangle(region);
    }

    public void setRegion(@Nullable Rectangle region) {
        this.region = region == null ? null : new Rectangle(region);
    }

    public record RemoteStream(UUID owner, ScreenShareStreamPacket.Status status, int width, int height, int fps) {
    }

}
