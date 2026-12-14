package de.maxhenkel.voicechat.voice.client.screenshare;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.texture.TextureResources;

import javax.annotation.Nullable;

public class LocalScreenPreview implements ScreenFrameSource {

    private final Object lock;
    private final ScreenTexture texture;
    private int[] pixels;
    private int width;
    private int height;
    private boolean dirty;
    private volatile boolean hasFrame;

    public LocalScreenPreview() {
        this.lock = new Object();
        this.texture = new ScreenTexture("voicechat_screen_share_preview");
        this.pixels = new int[0];
    }

    public void offer(int[] argb, int frameWidth, int frameHeight) {
        int size = frameWidth * frameHeight;
        if (size <= 0 || argb.length < size) {
            return;
        }
        synchronized (lock) {
            if (pixels.length != size) {
                pixels = new int[size];
            }
            System.arraycopy(argb, 0, pixels, 0, size);
            width = frameWidth;
            height = frameHeight;
            dirty = true;
        }
    }

    @Nullable
    @Override
    public TextureResources updateTexture() {
        synchronized (lock) {
            if (dirty) {
                texture.upload(pixels, width, height);
                dirty = false;
                hasFrame = true;
            }
        }
        return texture.getTexture();
    }

    @Override
    public boolean hasFrame() {
        return hasFrame;
    }

    @Override
    public int getWidth() {
        return texture.getWidth();
    }

    @Override
    public int getHeight() {
        return texture.getHeight();
    }

    public void close() {
        RenderSystem.assertOnRenderThread();
        synchronized (lock) {
            texture.close();
            hasFrame = false;
        }
    }

}
