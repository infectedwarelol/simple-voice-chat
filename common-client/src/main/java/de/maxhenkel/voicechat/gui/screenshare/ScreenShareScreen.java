package de.maxhenkel.voicechat.gui.screenshare;

import de.maxhenkel.voicechat.VoicechatClient;
import de.maxhenkel.voicechat.net.ScreenShareStreamPacket;
import de.maxhenkel.voicechat.voice.client.ClientManager;
import de.maxhenkel.voicechat.voice.client.screenshare.ClientScreenShareManager;
import de.maxhenkel.voicechat.voice.client.screenshare.ScreenCapture;
import de.maxhenkel.voicechat.voice.client.screenshare.ScreenCaptureSource;
import de.maxhenkel.voicechat.voice.client.screenshare.ScreenFrameSource;
import de.maxhenkel.voicechat.voice.client.screenshare.ScreenShareQuality;
import de.maxhenkel.voicechat.voice.client.screenshare.ScreenShareViewer;
import de.maxhenkel.voicechat.voice.client.screenshare.ScreenSharingSession;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.awt.Rectangle;
import java.util.List;
import java.util.Objects;

public class ScreenShareScreen extends Screen {

    private static final Component TITLE = Component.translatable("gui.voicechat.screen_share.title");
    private static final Component STREAMS = Component.translatable("gui.voicechat.screen_share.active_streams");
    private static final Component NO_STREAMS = Component.translatable("gui.voicechat.screen_share.no_streams");
    private static final Component SELECT_STREAM = Component.translatable("message.voicechat.screen_share.select_stream");
    private static final Component WAITING = Component.translatable("message.voicechat.screen_share.waiting");
    private static final int MARGIN = 10;
    private static final int LIST_WIDTH = 130;
    private static final int ROW_HEIGHT = 22;
    private static final int CONTROLS_HEIGHT = 56;
    private static final int PANEL_COLOR = 0xC0101010;
    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final int MUTED_TEXT_COLOR = 0xFFAAAAAA;
    private static final int ERROR_TEXT_COLOR = 0xFFFF6060;

    @Nullable
    private final Screen parent;
    private String stateSignature;
    private EditBox regionX;
    private EditBox regionY;
    private EditBox regionWidth;
    private EditBox regionHeight;

    public ScreenShareScreen(@Nullable Screen parent) {
        super(TITLE);
        this.parent = parent;
        this.stateSignature = "";
    }

    private ClientScreenShareManager manager() {
        return ClientManager.getScreenShareManager();
    }

    @Override
    protected void init() {
        super.init();
        regionX = null;
        regionY = null;
        regionWidth = null;
        regionHeight = null;
        ClientScreenShareManager manager = manager();
        stateSignature = computeSignature();

        int listX = MARGIN + 6;
        int rowY = MARGIN + 24;
        int maxRows = Math.max(1, (height - MARGIN * 2 - CONTROLS_HEIGHT - 60) / ROW_HEIGHT);
        ScreenShareViewer viewer = manager.getViewer();
        List<ClientScreenShareManager.RemoteStream> streams = manager.getStreams();
        if (manager.getOwnStatus() != null) {
            Component ownLabel = Component.translatable(manager.getOwnStatus() == ScreenShareStreamPacket.Status.PAUSED ? "gui.voicechat.screen_share.own_stream_paused" : "gui.voicechat.screen_share.own_stream");
            Button own = Button.builder(viewer == null ? Component.literal("> ").append(ownLabel) : ownLabel, pressed -> manager.stopWatching())
                    .bounds(listX, rowY, LIST_WIDTH - 12, 20)
                    .build();
            addRenderableWidget(own);
            rowY += ROW_HEIGHT;
            maxRows = Math.max(1, maxRows - 1);
        }
        for (int i = 0; i < streams.size() && i < maxRows; i++) {
            ClientScreenShareManager.RemoteStream stream = streams.get(i);
            boolean watching = viewer != null && viewer.getOwner().equals(stream.owner());
            Component label = Component.translatable(
                    stream.status() == ScreenShareStreamPacket.Status.PAUSED ? "gui.voicechat.screen_share.stream_paused" : "gui.voicechat.screen_share.stream_live",
                    ClientScreenShareManager.getName(stream.owner())
            );
            Button button = Button.builder(watching ? Component.literal("> ").append(label) : label, pressed -> manager.watch(stream.owner()))
                    .bounds(listX, rowY + i * ROW_HEIGHT, LIST_WIDTH - 12, 20)
                    .tooltip(Tooltip.create(Component.translatable("gui.voicechat.screen_share.stream_info", stream.width(), stream.height(), stream.fps())))
                    .build();
            addRenderableWidget(button);
        }
        if (viewer != null) {
            addRenderableWidget(Button.builder(Component.translatable("gui.voicechat.screen_share.stop_watching"), pressed -> manager.stopWatching())
                    .bounds(listX, rowY + Math.min(streams.size(), maxRows) * ROW_HEIGHT + 4, LIST_WIDTH - 12, 20)
                    .build());
            addRenderableWidget(Button.builder(Component.translatable("gui.voicechat.screen_share.fullscreen"), pressed -> minecraft.gui.setScreen(new ScreenShareViewerScreen(this)))
                    .bounds(width - MARGIN - 90, height - MARGIN - CONTROLS_HEIGHT - 24, 84, 20)
                    .build());
        }

        initControls(manager);
    }

    private void initControls(ClientScreenShareManager manager) {
        int y = height - MARGIN - CONTROLS_HEIGHT + 6;
        int x = MARGIN + 6;
        ScreenShareStreamPacket.Status ownStatus = manager.getOwnStatus();
        boolean sharing = ownStatus != null || manager.isStarting();

        Button startStop = Button.builder(Component.translatable(sharing ? "gui.voicechat.screen_share.stop" : "gui.voicechat.screen_share.start"), pressed -> {
            if (manager.getOwnStatus() != null || manager.isStarting()) {
                manager.stopSharing();
            } else {
                manager.startSharing();
            }
            rebuildWidgets();
        }).bounds(x, y, 90, 20).build();
        Component blocker = manager.getStartBlocker();
        if (!sharing && blocker != null) {
            startStop.active = false;
            startStop.setTooltip(Tooltip.create(blocker));
        }
        addRenderableWidget(startStop);
        x += 94;

        boolean paused = ownStatus == ScreenShareStreamPacket.Status.PAUSED;
        Button pause = Button.builder(Component.translatable(paused ? "gui.voicechat.screen_share.resume" : "gui.voicechat.screen_share.pause"), pressed -> {
            manager.setPaused(manager.getOwnStatus() != ScreenShareStreamPacket.Status.PAUSED);
            rebuildWidgets();
        }).bounds(x, y, 80, 20).build();
        pause.active = ownStatus != null;
        addRenderableWidget(pause);
        x += 84;

        Button source = Button.builder(Component.translatable("gui.voicechat.screen_share.source", manager.getSource().getTranslation()), pressed -> {
            manager.setSource(manager.getSource().next());
            rebuildWidgets();
        }).bounds(x, y, 130, 20).build();
        source.active = !sharing;
        Component unsupported = ScreenCapture.getUnsupportedReason(manager.getSource());
        if (unsupported != null) {
            source.setTooltip(Tooltip.create(unsupported));
        }
        addRenderableWidget(source);
        x += 134;

        int displayCount = ScreenCapture.getUnsupportedReason(ScreenCaptureSource.DISPLAY) == null ? ScreenCapture.getDisplayBounds().size() : 0;
        Button display = Button.builder(Component.translatable("gui.voicechat.screen_share.display", manager.getDisplayIndex() + 1), pressed -> {
            manager.setDisplayIndex(displayCount <= 0 ? 0 : (manager.getDisplayIndex() + 1) % displayCount);
            rebuildWidgets();
        }).bounds(x, y, 80, 20).build();
        display.active = !sharing && displayCount > 1;
        addRenderableWidget(display);
        x += 84;

        Button quality = Button.builder(Component.translatable("gui.voicechat.screen_share.quality", VoicechatClient.CLIENT_CONFIG.screenShareQuality.get().getTranslation()), pressed -> {
            ScreenShareQuality next = VoicechatClient.CLIENT_CONFIG.screenShareQuality.get().next();
            VoicechatClient.CLIENT_CONFIG.screenShareQuality.set(next).save();
            rebuildWidgets();
        }).bounds(x, y, 120, 20).build();
        quality.active = !sharing;
        quality.setTooltip(Tooltip.create(Component.translatable("gui.voicechat.screen_share.quality_tooltip")));
        addRenderableWidget(quality);

        if (manager.getSource() == ScreenCaptureSource.REGION) {
            initRegionBoxes(manager, MARGIN + 6, y + 26, sharing);
        }
    }

    private void initRegionBoxes(ClientScreenShareManager manager, int x, int y, boolean sharing) {
        Rectangle region = manager.getRegion();
        regionX = regionBox(x, y, "gui.voicechat.screen_share.region_x", region == null ? 0 : region.x, sharing);
        regionY = regionBox(x + 60, y, "gui.voicechat.screen_share.region_y", region == null ? 0 : region.y, sharing);
        regionWidth = regionBox(x + 120, y, "gui.voicechat.screen_share.region_width", region == null ? 1280 : region.width, sharing);
        regionHeight = regionBox(x + 180, y, "gui.voicechat.screen_share.region_height", region == null ? 720 : region.height, sharing);
        updateRegion();
    }

    private EditBox regionBox(int x, int y, String translationKey, int value, boolean sharing) {
        EditBox box = new EditBox(font, x, y, 54, 18, Component.translatable(translationKey));
        box.setMaxLength(5);
        box.setValue(String.valueOf(value));
        box.setTooltip(Tooltip.create(Component.translatable(translationKey)));
        box.setResponder(text -> updateRegion());
        box.active = !sharing;
        addRenderableWidget(box);
        return box;
    }

    private void updateRegion() {
        if (regionX == null || regionY == null || regionWidth == null || regionHeight == null) {
            return;
        }
        Integer x = parse(regionX.getValue());
        Integer y = parse(regionY.getValue());
        Integer regionW = parse(regionWidth.getValue());
        Integer regionH = parse(regionHeight.getValue());
        if (x == null || y == null || regionW == null || regionH == null || regionW <= 0 || regionH <= 0) {
            manager().setRegion(null);
            return;
        }
        manager().setRegion(new Rectangle(x, y, regionW, regionH));
    }

    @Nullable
    private static Integer parse(String value) {
        try {
            int parsed = Integer.parseInt(value.trim());
            return parsed < 0 ? null : parsed;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String computeSignature() {
        ClientScreenShareManager manager = manager();
        ScreenShareViewer viewer = manager.getViewer();
        return manager.getStreams() + "|" + (viewer == null ? "" : viewer.getOwner()) + "|" + manager.getOwnStatus() + "|" + manager.isStarting() + "|" + manager.getSource() + "|" + (manager.getStartBlocker() == null);
    }

    @Override
    public void tick() {
        super.tick();
        String signature = computeSignature();
        if (!Objects.equals(signature, stateSignature)) {
            rebuildWidgets();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics) {
        ClientScreenShareManager manager = manager();
        guiGraphics.fill(MARGIN, MARGIN, width - MARGIN, height - MARGIN, PANEL_COLOR);
        guiGraphics.centeredText(font, TITLE, width / 2, MARGIN + 6, TEXT_COLOR);
        guiGraphics.text(font, STREAMS, MARGIN + 6, MARGIN + 12, MUTED_TEXT_COLOR);
        if (manager.getStreams().isEmpty() && manager.getOwnStatus() == null) {
            guiGraphics.text(font, NO_STREAMS, MARGIN + 6, MARGIN + 30, MUTED_TEXT_COLOR);
        }

        int previewLeft = MARGIN + LIST_WIDTH;
        int previewTop = MARGIN + 22;
        int previewRight = width - MARGIN - 6;
        int previewBottom = height - MARGIN - CONTROLS_HEIGHT - 28;
        ScreenShareViewer viewer = manager.getViewer();
        if (previewRight - previewLeft > 20 && previewBottom - previewTop > 20) {
            ScreenFrameSource frameSource = viewer;
            if (frameSource == null && manager.getOwnStatus() != null && manager.getSession() != null) {
                frameSource = manager.getSession().getPreview();
            }
            ScreenShareRenderer.render(guiGraphics, font, frameSource, previewLeft, previewTop, previewRight, previewBottom, false, frameSource == null ? SELECT_STREAM : WAITING);
        }

        guiGraphics.text(font, statusLine(manager), MARGIN + 6, height - MARGIN - CONTROLS_HEIGHT - 18, statusColor(manager));
        super.extractRenderState(guiGraphics);
    }

    private static Component statusLine(ClientScreenShareManager manager) {
        ScreenShareStreamPacket.Status status = manager.getOwnStatus();
        ScreenSharingSession session = manager.getSession();
        if (status != null && session != null) {
            String key = status == ScreenShareStreamPacket.Status.PAUSED ? "gui.voicechat.screen_share.status_paused" : "gui.voicechat.screen_share.status_live";
            return Component.translatable(key, session.getCurrentFps(), Math.round(session.getCurrentScale() * 100D));
        }
        if (manager.isStarting()) {
            return Component.translatable(ScreenCapture.usesSystemPicker() ? "gui.voicechat.screen_share.status_picking" : "gui.voicechat.screen_share.status_starting");
        }
        Component blocker = manager.getStartBlocker();
        return blocker != null ? blocker : Component.translatable("gui.voicechat.screen_share.status_ready");
    }

    private static int statusColor(ClientScreenShareManager manager) {
        if (manager.getOwnStatus() != null) {
            return TEXT_COLOR;
        }
        return manager.getStartBlocker() != null ? ERROR_TEXT_COLOR : MUTED_TEXT_COLOR;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

}
