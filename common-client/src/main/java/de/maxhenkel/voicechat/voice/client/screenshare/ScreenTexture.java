package de.maxhenkel.voicechat.voice.client.screenshare;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.lwjgl.system.MemoryUtil;

import javax.annotation.Nullable;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

public class ScreenTexture {

    private final String name;
    @Nullable
    private DynamicTexture texture;
    private final List<DynamicTexture> retiredTextures = new ArrayList<>();

    public ScreenTexture(String name) {
        this.name = name;
    }

    public void upload(int[] argb, int width, int height) {
        releaseRetired();
        NativeImage image = texture == null ? null : texture.getPixels();
        if (image == null || image.getWidth() != width || image.getHeight() != height) {
            retireCurrent();
            image = new NativeImage(width, height, false);
            copyPixels(argb, image);
            texture = new DynamicTexture(() -> name, image);
        } else {
            copyPixels(argb, image);
            texture.upload();
        }
    }

    private static void copyPixels(int[] argb, NativeImage target) {
        int size = target.getWidth() * target.getHeight();
        IntBuffer buffer = MemoryUtil.memIntBuffer(target.getPointer(), size);
        for (int i = 0; i < size; i++) {
            int pixel = argb[i];
            buffer.put(i, 0xFF000000 | (pixel & 0xFF) << 16 | (pixel & 0xFF00) | (pixel >> 16) & 0xFF);
        }
    }

    @Nullable
    public DynamicTexture getTexture() {
        return texture;
    }

    public int getWidth() {
        NativeImage image = texture == null ? null : texture.getPixels();
        return image == null ? 0 : image.getWidth();
    }

    public int getHeight() {
        NativeImage image = texture == null ? null : texture.getPixels();
        return image == null ? 0 : image.getHeight();
    }

    private void retireCurrent() {
        if (texture != null) {
            retiredTextures.add(texture);
            texture = null;
        }
    }

    private void releaseRetired() {
        for (DynamicTexture retired : retiredTextures) {
            retired.close();
        }
        retiredTextures.clear();
    }

    public void close() {
        releaseRetired();
        if (texture != null) {
            texture.close();
            texture = null;
        }
    }

}
