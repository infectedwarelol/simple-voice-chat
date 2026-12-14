package de.maxhenkel.voicechat.gui.screenshare;

import de.maxhenkel.voicechat.Voicechat;
import de.maxhenkel.voicechat.VoicechatClient;
import de.maxhenkel.voicechat.gui.GameProfileUtils;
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
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

import javax.annotation.Nullable;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public class ScreenShareScreen extends Screen {

    private static final Component TITLE = Component.translatable("gui.voicechat.screen_share.title");
    private static final Component LIVE_NOW = Component.translatable("gui.voicechat.screen_share.live_now");
    private static final Component NO_STREAMS = Component.translatable("gui.voicechat.screen_share.no_streams");
    private static final Component SELECT_STREAM = Component.translatable("message.voicechat.screen_share.select_stream");
    private static final Component WAITING = Component.translatable("message.voicechat.screen_share.waiting");
    private static final Component LIVE = Component.translatable("gui.voicechat.screen_share.live");
    private static final Component PAUSED = Component.translatable("gui.voicechat.screen_share.paused_badge");
    private static final Component YOU = Component.translatable("gui.voicechat.screen_share.you");
    private static final Component SHARING_TITLE = Component.translatable("gui.voicechat.screen_share.sharing_title");
    private static final Component SHARING_HINT = Component.translatable("gui.voicechat.screen_share.sharing_hint");
    private static final Identifier SCREEN_SHARE_ICON = Identifier.fromNamespaceAndPath(Voicechat.MODID, "icons/screen_share");
    private static final int SELF_TILE_WIDTH = 128;

    private static final int SIDEBAR_WIDTH = 150;
    private static final int ROW_HEIGHT = 24;
    private static final int ROW_TOP = 40;
    private static final int GAP = 12;
    private static final int BAR_HEIGHT = 52;
    private static final int REGION_HEIGHT = 24;
    private static final int APP_COLOR = 0xFF313338;
    private static final int SIDEBAR_COLOR = 0xFF2B2D31;
    private static final int TILE_COLOR = 0xFF1E1F22;
    private static final int ROW_SELECTED_COLOR = 0xFF404249;
    private static final int ROW_HOVER_COLOR = 0xFF35373C;
    private static final int HEADER_COLOR = 0xFF949BA4;
    private static final int NAME_COLOR = 0xFFB5BAC1;
    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final int ERROR_TEXT_COLOR = 0xFFF23F43;
    private static final int LIVE_COLOR = 0xFFED4245;
    private static final int PAUSED_COLOR = 0xFF4E5058;
    private static final int OVERLAY_COLOR = 0xB0000000;
    private static final int SELECTED_ACCENT_COLOR = 0xFFFFFFFF;

    @Nullable
    private final Screen parent;
    private final List<Row> rows;
    private String stateSignature;
    @Nullable
    private EditBox regionX;
    @Nullable
    private EditBox regionY;
    @Nullable
    private EditBox regionWidth;
    @Nullable
    private EditBox regionHeight;

    public ScreenShareScreen(@Nullable Screen parent) {
        super(TITLE);
        this.parent = parent;
        this.rows = new ArrayList<>();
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
        buildRows(manager);

        int[] stage = stageBounds(manager);
        if (manager.getViewer() != null) {
            addRenderableWidget(Button.builder(Component.translatable("gui.voicechat.screen_share.fullscreen"), pressed -> minecraft.gui.setScreen(new ScreenShareViewerScreen(this)))
                    .bounds(stage[2] - 76, stage[1] + 6, 70, 20)
                    .build());
        }
        initControls(manager);
    }

    private void buildRows(ClientScreenShareManager manager) {
        rows.clear();
        int maxRows = Math.max(1, (height - ROW_TOP - 8) / ROW_HEIGHT);
        if (manager.getOwnStatus() != null && minecraft.player != null) {
            rows.add(new Row(minecraft.player.getUUID(), YOU, manager.getOwnStatus(), true));
        }
        for (ClientScreenShareManager.RemoteStream stream : manager.getStreams()) {
            if (rows.size() >= maxRows) {
                break;
            }
            rows.add(new Row(stream.owner(), ClientScreenShareManager.getName(stream.owner()), stream.status(), false));
        }
    }

    private boolean hasRegionRow(ClientScreenShareManager manager) {
        return manager.getSource() == ScreenCaptureSource.REGION;
    }

    private int[] stageBounds(ClientScreenShareManager manager) {
        int left = SIDEBAR_WIDTH + GAP;
        int top = GAP;
        int right = width - GAP;
        int bottom = height - BAR_HEIGHT - (hasRegionRow(manager) ? REGION_HEIGHT : 0) - 4;
        return new int[]{left, top, right, bottom};
    }

    private void initControls(ClientScreenShareManager manager) {
        ScreenShareStreamPacket.Status ownStatus = manager.getOwnStatus();
        boolean sharing = ownStatus != null || manager.isStarting();
        int[] widths = {100, 70, 110, 70, 110};
        int total = 0;
        for (int value : widths) {
            total += value;
        }
        total += (widths.length - 1) * 4;
        int stageCenter = (SIDEBAR_WIDTH + GAP + width - GAP) / 2;
        int x = Math.max(SIDEBAR_WIDTH + GAP, stageCenter - total / 2);
        int y = height - BAR_HEIGHT / 2 - 4;

        Button startStop = Button.builder(Component.translatable(sharing ? "gui.voicechat.screen_share.stop" : "gui.voicechat.screen_share.start"), pressed -> {
            if (manager.getOwnStatus() != null || manager.isStarting()) {
                manager.stopSharing();
            } else {
                manager.startSharing();
            }
            rebuildWidgets();
        }).bounds(x, y, widths[0], 20).build();
        Component blocker = manager.getStartBlocker();
        if (!sharing && blocker != null) {
            startStop.active = false;
            startStop.setTooltip(Tooltip.create(blocker));
        }
        addRenderableWidget(startStop);
        x += widths[0] + 4;

        boolean paused = ownStatus == ScreenShareStreamPacket.Status.PAUSED;
        Button pause = Button.builder(Component.translatable(paused ? "gui.voicechat.screen_share.resume" : "gui.voicechat.screen_share.pause"), pressed -> {
            manager.setPaused(manager.getOwnStatus() != ScreenShareStreamPacket.Status.PAUSED);
            rebuildWidgets();
        }).bounds(x, y, widths[1], 20).build();
        pause.active = ownStatus != null;
        addRenderableWidget(pause);
        x += widths[1] + 4;

        Button source = Button.builder(Component.translatable("gui.voicechat.screen_share.source", manager.getSource().getTranslation()), pressed -> {
            manager.setSource(manager.getSource().next());
            rebuildWidgets();
        }).bounds(x, y, widths[2], 20).build();
        source.active = !sharing;
        Component unsupported = ScreenCapture.getUnsupportedReason(manager.getSource());
        if (unsupported != null) {
            source.setTooltip(Tooltip.create(unsupported));
        }
        addRenderableWidget(source);
        x += widths[2] + 4;

        int displayCount = ScreenCapture.getUnsupportedReason(ScreenCaptureSource.DISPLAY) == null ? ScreenCapture.getDisplayBounds().size() : 0;
        Button display = Button.builder(Component.translatable("gui.voicechat.screen_share.display", manager.getDisplayIndex() + 1), pressed -> {
            manager.setDisplayIndex(displayCount <= 0 ? 0 : (manager.getDisplayIndex() + 1) % displayCount);
            rebuildWidgets();
        }).bounds(x, y, widths[3], 20).build();
        display.active = !sharing && displayCount > 1;
        if (ScreenCapture.usesSystemPicker()) {
            display.setTooltip(Tooltip.create(Component.translatable("gui.voicechat.screen_share.status_picking")));
        }
        addRenderableWidget(display);
        x += widths[3] + 4;

        Button quality = Button.builder(Component.translatable("gui.voicechat.screen_share.quality", VoicechatClient.CLIENT_CONFIG.screenShareQuality.get().getTranslation()), pressed -> {
            ScreenShareQuality next = VoicechatClient.CLIENT_CONFIG.screenShareQuality.get().next();
            VoicechatClient.CLIENT_CONFIG.screenShareQuality.set(next).save();
            rebuildWidgets();
        }).bounds(x, y, widths[4], 20).build();
        quality.active = !sharing;
        quality.setTooltip(Tooltip.create(Component.translatable("gui.voicechat.screen_share.quality_tooltip")));
        addRenderableWidget(quality);

        if (hasRegionRow(manager)) {
            int regionLeft = stageCenter - 117;
            initRegionBoxes(manager, regionLeft, height - BAR_HEIGHT - REGION_HEIGHT + 2, sharing);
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

    @Nullable
    private UUID selectedOwner(ClientScreenShareManager manager) {
        ScreenShareViewer viewer = manager.getViewer();
        if (viewer != null) {
            return viewer.getOwner();
        }
        if (manager.getOwnStatus() != null && minecraft.player != null) {
            return minecraft.player.getUUID();
        }
        return null;
    }

    private String computeSignature() {
        ClientScreenShareManager manager = manager();
        ScreenShareViewer viewer = manager.getViewer();
        return manager.getStreams() + "|" + (viewer == null ? "" : viewer.getOwner()) + "|" + manager.getOwnStatus() + "|" + manager.isStarting() + "|" + manager.getSource() + "|" + (manager.getStartBlocker() == null);
    }

    @Override
    public void tick() {
        super.tick();
        if (!Objects.equals(computeSignature(), stateSignature)) {
            rebuildWidgets();
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0 && event.x() >= 8 && event.x() < SIDEBAR_WIDTH - 8) {
            int index = (int) Math.floor((event.y() - ROW_TOP) / ROW_HEIGHT);
            if (event.y() >= ROW_TOP && index >= 0 && index < rows.size()) {
                Row row = rows.get(index);
                ClientScreenShareManager manager = manager();
                if (row.own()) {
                    manager.stopWatching();
                } else {
                    ScreenShareViewer viewer = manager.getViewer();
                    if (viewer != null && viewer.getOwner().equals(row.owner())) {
                        manager.stopWatching();
                    } else {
                        manager.watch(row.owner());
                    }
                }
                rebuildWidgets();
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float delta) {
        ClientScreenShareManager manager = manager();
        guiGraphics.fill(0, 0, width, height, APP_COLOR);
        renderSidebar(guiGraphics, manager);
        renderStage(guiGraphics, manager);
        Component status = statusLine(manager);
        int stageCenter = (SIDEBAR_WIDTH + GAP + width - GAP) / 2;
        guiGraphics.centeredText(font, status, stageCenter, height - BAR_HEIGHT + 4, statusColor(manager));
        super.extractRenderState(guiGraphics, mouseX, mouseY, delta);
    }

    private void renderSidebar(GuiGraphicsExtractor guiGraphics, ClientScreenShareManager manager) {
        guiGraphics.fill(0, 0, SIDEBAR_WIDTH, height, SIDEBAR_COLOR);
        guiGraphics.text(font, TITLE, 12, 12, TEXT_COLOR, false);
        guiGraphics.text(font, LIVE_NOW, 12, ROW_TOP - 12, HEADER_COLOR, false);
        if (rows.isEmpty()) {
            guiGraphics.text(font, NO_STREAMS, 12, ROW_TOP + 6, HEADER_COLOR, false);
            return;
        }
        UUID selected = selectedOwner(manager);
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            int top = ROW_TOP + i * ROW_HEIGHT;
            int left = 8;
            int right = SIDEBAR_WIDTH - 8;
            boolean isSelected = row.owner().equals(selected);
            boolean hovered = isMouseOver(left, top, right, top + ROW_HEIGHT - 2);
            if (isSelected) {
                guiGraphics.fill(left, top, right, top + ROW_HEIGHT - 2, ROW_SELECTED_COLOR);
            } else if (hovered) {
                guiGraphics.fill(left, top, right, top + ROW_HEIGHT - 2, ROW_HOVER_COLOR);
            }
            renderFace(guiGraphics, row.owner(), left + 4, top + 3, 16);
            Component badge = row.status() == ScreenShareStreamPacket.Status.PAUSED ? PAUSED : LIVE;
            int badgeWidth = font.width(badge) + 6;
            int nameRight = right - badgeWidth - 8;
            String name = font.plainSubstrByWidth(row.name().getString(), nameRight - (left + 26));
            guiGraphics.text(font, name, left + 26, top + 7, isSelected || hovered ? TEXT_COLOR : NAME_COLOR, false);
            renderBadge(guiGraphics, badge, right - badgeWidth - 4, top + 5, row.status() == ScreenShareStreamPacket.Status.PAUSED ? PAUSED_COLOR : LIVE_COLOR);
        }
    }

    private boolean isMouseOver(int left, int top, int right, int bottom) {
        double mouseX = minecraft.mouseHandler.getScaledXPos(minecraft.getWindow());
        double mouseY = minecraft.mouseHandler.getScaledYPos(minecraft.getWindow());
        return mouseX >= left && mouseX < right && mouseY >= top && mouseY < bottom;
    }

    private void renderStage(GuiGraphicsExtractor guiGraphics, ClientScreenShareManager manager) {
        int[] stage = stageBounds(manager);
        int left = stage[0];
        int top = stage[1];
        int right = stage[2];
        int bottom = stage[3];
        if (right - left < 20 || bottom - top < 20) {
            return;
        }
        guiGraphics.fill(left, top, right, bottom, TILE_COLOR);
        ScreenFrameSource source = manager.getViewer();
        if (source == null && manager.getOwnStatus() != null) {
            renderSharingCard(guiGraphics, manager, left, top, right, bottom);
            return;
        }
        if (source == null) {
            guiGraphics.centeredText(font, rows.isEmpty() ? NO_STREAMS : SELECT_STREAM, (left + right) / 2, (top + bottom - font.lineHeight) / 2, HEADER_COLOR);
            return;
        }
        ScreenShareRenderer.render(guiGraphics, font, source, left, top, right, bottom, false, WAITING);
        UUID owner = selectedOwner(manager);
        if (owner == null) {
            return;
        }
        boolean own = minecraft.player != null && owner.equals(minecraft.player.getUUID());
        ScreenShareStreamPacket.Status status = own ? manager.getOwnStatus() : streamStatus(manager, owner);
        boolean paused = status == ScreenShareStreamPacket.Status.PAUSED;
        renderBadge(guiGraphics, paused ? PAUSED : LIVE, left + 8, top + 8, paused ? PAUSED_COLOR : LIVE_COLOR);

        Component name = own ? YOU : ClientScreenShareManager.getName(owner);
        int nameWidth = font.width(name);
        int pillLeft = left + 8;
        int pillTop = bottom - 8 - 18;
        guiGraphics.fill(pillLeft, pillTop, pillLeft + nameWidth + 30, pillTop + 18, OVERLAY_COLOR);
        renderFace(guiGraphics, owner, pillLeft + 4, pillTop + 3, 12);
        guiGraphics.text(font, name, pillLeft + 22, pillTop + 5, TEXT_COLOR, false);

        if (own && paused) {
            Component pausedText = Component.translatable("gui.voicechat.screen_share.status_paused_short");
            int textWidth = font.width(pausedText);
            int centerX = (left + right) / 2;
            int centerY = (top + bottom) / 2;
            guiGraphics.fill(centerX - textWidth / 2 - 8, centerY - 10, centerX + textWidth / 2 + 8, centerY + 10, OVERLAY_COLOR);
            guiGraphics.centeredText(font, pausedText, centerX, centerY - font.lineHeight / 2, TEXT_COLOR);
        }
        renderSelfTile(guiGraphics, manager, right, bottom);
        guiGraphics.outline(left, top, right - left, bottom - top, isMouseOver(left, top, right, bottom) ? SELECTED_ACCENT_COLOR : TILE_COLOR);
    }

    private void renderSharingCard(GuiGraphicsExtractor guiGraphics, ClientScreenShareManager manager, int left, int top, int right, int bottom) {
        int centerX = (left + right) / 2;
        int centerY = (top + bottom) / 2;
        boolean paused = manager.getOwnStatus() == ScreenShareStreamPacket.Status.PAUSED;
        int cardWidth = Math.min(right - left - 16, Math.max(220, font.width(SHARING_HINT) + 24));
        int cardHeight = 74;
        int cardLeft = centerX - cardWidth / 2;
        int cardTop = centerY - cardHeight / 2;
        guiGraphics.fill(cardLeft, cardTop, cardLeft + cardWidth, cardTop + cardHeight, SIDEBAR_COLOR);
        guiGraphics.blitSprite(RenderPipelines.GUI_TEXTURED, SCREEN_SHARE_ICON, centerX - 8, cardTop + 10, 16, 16);
        guiGraphics.centeredText(font, paused ? Component.translatable("gui.voicechat.screen_share.status_paused_short") : SHARING_TITLE, centerX, cardTop + 32, TEXT_COLOR);
        guiGraphics.centeredText(font, SHARING_HINT, centerX, cardTop + 48, HEADER_COLOR);
        renderBadge(guiGraphics, paused ? PAUSED : LIVE, left + 8, top + 8, paused ? PAUSED_COLOR : LIVE_COLOR);
    }

    private void renderSelfTile(GuiGraphicsExtractor guiGraphics, ClientScreenShareManager manager, int right, int bottom) {
        ScreenSharingSession session = manager.getSession();
        if (manager.getOwnStatus() == null || session == null || manager.getViewer() == null) {
            return;
        }
        int tileWidth = SELF_TILE_WIDTH;
        int tileHeight = SELF_TILE_WIDTH * 9 / 16;
        int tileRight = right - 8;
        int tileBottom = bottom - 8;
        int tileLeft = tileRight - tileWidth;
        int tileTop = tileBottom - tileHeight;
        guiGraphics.fill(tileLeft - 1, tileTop - 1, tileRight + 1, tileBottom + 1, SIDEBAR_COLOR);
        ScreenShareRenderer.render(guiGraphics, font, session.getPreview(), tileLeft, tileTop, tileRight, tileBottom, false, WAITING);
        renderBadge(guiGraphics, YOU, tileLeft + 3, tileBottom - font.lineHeight - 6, OVERLAY_COLOR);
    }

    @Nullable
    private static ScreenShareStreamPacket.Status streamStatus(ClientScreenShareManager manager, UUID owner) {
        for (ClientScreenShareManager.RemoteStream stream : manager.getStreams()) {
            if (stream.owner().equals(owner)) {
                return stream.status();
            }
        }
        return null;
    }

    private void renderBadge(GuiGraphicsExtractor guiGraphics, Component label, int x, int y, int color) {
        int badgeWidth = font.width(label) + 6;
        guiGraphics.fill(x, y, x + badgeWidth, y + font.lineHeight + 3, color);
        guiGraphics.text(font, label, x + 3, y + 2, TEXT_COLOR, false);
    }

    private static void renderFace(GuiGraphicsExtractor guiGraphics, UUID owner, int x, int y, int size) {
        PlayerSkin skin = GameProfileUtils.getSkin(owner);
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, skin.body().texturePath(), x, y, 8, 8, size, size, 8, 8, 64, 64);
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, skin.body().texturePath(), x, y, 40, 8, size, size, 8, 8, 64, 64);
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
            return NAME_COLOR;
        }
        return manager.getStartBlocker() != null ? ERROR_TEXT_COLOR : HEADER_COLOR;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private record Row(UUID owner, Component name, ScreenShareStreamPacket.Status status, boolean own) {
    }

}
