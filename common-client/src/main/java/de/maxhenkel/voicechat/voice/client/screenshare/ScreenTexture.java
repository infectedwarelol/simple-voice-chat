package de.maxhenkel.voicechat.voice.client.screenshare;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.renderer.texture.TextureResources;
import org.lwjgl.system.MemoryUtil;

import javax.annotation.Nullable;
import java.nio.IntBuffer;

public class ScreenTexture {

    private final String name;
    @Nullable
    private NativeImage image;
    @Nullable
    private TextureResources texture;

    public ScreenTexture(String name) {
        this.name = name;
    }

    public void upload(int[] argb, int width, int height) {
        if (image == null || texture == null || image.getWidth() != width || image.getHeight() != height) {
            close();
            image = new NativeImage(width, height, false);
            copyPixels(argb, image);
            texture = TextureResources.from2dImage(() -> name, image, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
        } else {
            copyPixels(argb, image);
            image.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), texture.texture());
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
    public TextureResources getTexture() {
        return texture;
    }

    public int getWidth() {
        return image == null ? 0 : image.getWidth();
    }

    public int getHeight() {
        return image == null ? 0 : image.getHeight();
    }

    public void close() {
        if (texture != null) {
            texture.close();
            texture = null;
        }
        if (image != null) {
            image.close();
            image = null;
        }
    }

}
