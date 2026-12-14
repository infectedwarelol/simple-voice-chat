package de.maxhenkel.voicechat.gui.screenshare;

import de.maxhenkel.voicechat.voice.client.ClientManager;
import de.maxhenkel.voicechat.voice.client.screenshare.ClientScreenShareManager;
import de.maxhenkel.voicechat.voice.client.screenshare.ScreenShareViewer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.List;

public class ScreenShareViewerScreen extends Screen {

    private static final Component TITLE = Component.translatable("gui.voicechat.screen_share.fullscreen");
    private static final Component NO_STREAM = Component.translatable("message.voicechat.screen_share.waiting");
    private static final Component HINT = Component.translatable("message.voicechat.screen_share.fullscreen_hint");
    private static final int OVERLAY_COLOR = 0xFFFFFFFF;
    private static final int OVERLAY_VISIBLE_TICKS = 60;

    @Nullable
    private final Screen parent;
    private boolean stretch;
    private int overlayTicks;

    public ScreenShareViewerScreen(@Nullable Screen parent) {
        super(TITLE);
        this.parent = parent;
        this.overlayTicks = OVERLAY_VISIBLE_TICKS;
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(Button.builder(stretchLabel(), button -> {
            stretch = !stretch;
            button.setMessage(stretchLabel());
        }).bounds(width - 86, 4, 82, 20).build());
    }

    private Component stretchLabel() {
        return Component.translatable(stretch ? "gui.voicechat.screen_share.scale.stretch" : "gui.voicechat.screen_share.scale.fit");
    }

    @Override
    public void tick() {
        super.tick();
        if (overlayTicks > 0) {
            overlayTicks--;
        }
        if (ClientManager.getScreenShareManager().getViewer() == null) {
            onClose();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float delta) {
        ClientScreenShareManager manager = ClientManager.getScreenShareManager();
        ScreenShareViewer viewer = manager.getViewer();
        ScreenShareRenderer.render(guiGraphics, font, viewer, 0, 0, width, height, stretch, NO_STREAM);
        if (viewer != null && overlayTicks > 0) {
            Component watching = Component.translatable("message.voicechat.screen_share.watching", ClientScreenShareManager.getName(viewer.getOwner()));
            guiGraphics.textWithBackdrop(font, watching, 6, 6, font.width(watching), OVERLAY_COLOR);
            guiGraphics.textWithBackdrop(font, HINT, 6, 6 + font.lineHeight + 4, font.width(HINT), OVERLAY_COLOR);
        }
        super.extractRenderState(guiGraphics, mouseX, mouseY, delta);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float delta) {

    }

    @Override
    public boolean keyPressed(KeyEvent keyEvent) {
        if (keyEvent.isLeft() || keyEvent.isRight()) {
            switchStream(keyEvent.isRight() ? 1 : -1);
            return true;
        }
        overlayTicks = OVERLAY_VISIBLE_TICKS;
        return super.keyPressed(keyEvent);
    }

    private void switchStream(int direction) {
        ClientScreenShareManager manager = ClientManager.getScreenShareManager();
        List<ClientScreenShareManager.RemoteStream> streams = manager.getStreams();
        ScreenShareViewer viewer = manager.getViewer();
        if (streams.size() < 2 || viewer == null) {
            return;
        }
        int current = 0;
        for (int i = 0; i < streams.size(); i++) {
            if (streams.get(i).owner().equals(viewer.getOwner())) {
                current = i;
                break;
            }
        }
        manager.watch(streams.get(Math.floorMod(current + direction, streams.size())).owner());
        overlayTicks = OVERLAY_VISIBLE_TICKS;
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
