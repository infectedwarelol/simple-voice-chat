package de.maxhenkel.voicechat.gui.screenshare;

import de.maxhenkel.voicechat.voice.client.screenshare.ScreenFrameSource;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;

public final class ScreenShareRenderer {

    private static final int BACKGROUND_COLOR = 0xFF000000;
    private static final int TEXT_COLOR = 0xFFAAAAAA;

    private ScreenShareRenderer() {

    }

    public static void render(GuiGraphicsExtractor guiGraphics, Font font, @Nullable ScreenFrameSource viewer, int left, int top, int right, int bottom, boolean stretch, Component placeholder) {
        DynamicTexture texture = viewer == null ? null : viewer.updateTexture();
        if (viewer == null || texture == null || !viewer.hasFrame() || viewer.getWidth() <= 0 || viewer.getHeight() <= 0) {
            guiGraphics.fill(left, top, right, bottom, BACKGROUND_COLOR);
            guiGraphics.centeredText(font, placeholder, (left + right) / 2, (top + bottom - font.lineHeight) / 2, TEXT_COLOR);
            return;
        }
        int areaWidth = right - left;
        int areaHeight = bottom - top;
        int drawWidth = areaWidth;
        int drawHeight = areaHeight;
        if (!stretch) {
            double scale = Math.min((double) areaWidth / viewer.getWidth(), (double) areaHeight / viewer.getHeight());
            drawWidth = Math.max(1, (int) (viewer.getWidth() * scale));
            drawHeight = Math.max(1, (int) (viewer.getHeight() * scale));
        }
        int x = left + (areaWidth - drawWidth) / 2;
        int y = top + (areaHeight - drawHeight) / 2;
        guiGraphics.fill(left, top, right, y, BACKGROUND_COLOR);
        guiGraphics.fill(left, y + drawHeight, right, bottom, BACKGROUND_COLOR);
        guiGraphics.fill(left, y, x, y + drawHeight, BACKGROUND_COLOR);
        guiGraphics.fill(x + drawWidth, y, right, y + drawHeight, BACKGROUND_COLOR);
        guiGraphics.blit(texture.getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR), x, x + drawWidth, y, y + drawHeight, 0F, 1F, 0F, 1F);
    }

}
