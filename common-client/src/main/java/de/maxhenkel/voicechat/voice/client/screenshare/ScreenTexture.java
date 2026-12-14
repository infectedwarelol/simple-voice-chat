package de.maxhenkel.voicechat.voice.client.screenshare;

import com.mojang.blaze3d.platform.NativeImage;
import de.maxhenkel.voicechat.Voicechat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryUtil;

import javax.annotation.Nullable;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

public class ScreenTexture {

    private static final AtomicLong TEXTURE_COUNTER = new AtomicLong();

    private final String name;
    @Nullable
    private DynamicTexture texture;
    @Nullable
    private Identifier identifier;
    private final List<Identifier> retiredIdentifiers = new ArrayList<>();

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
            identifier = Identifier.fromNamespaceAndPath(Voicechat.MODID, "screen_share/" + TEXTURE_COUNTER.incrementAndGet());
            Minecraft.getInstance().getTextureManager().register(identifier, texture);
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
    public Identifier getTexture() {
        return identifier;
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
        if (identifier != null) {
            retiredIdentifiers.add(identifier);
        }
        identifier = null;
        texture = null;
    }

    private void releaseRetired() {
        for (Identifier retired : retiredIdentifiers) {
            Minecraft.getInstance().getTextureManager().release(retired);
        }
        retiredIdentifiers.clear();
    }

    public void close() {
        retireCurrent();
        releaseRetired();
    }

}
