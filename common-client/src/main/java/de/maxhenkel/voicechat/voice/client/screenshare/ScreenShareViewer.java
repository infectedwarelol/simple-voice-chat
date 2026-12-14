package de.maxhenkel.voicechat.voice.client.screenshare;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import de.maxhenkel.voicechat.Voicechat;
import de.maxhenkel.voicechat.debug.VoicechatUncaughtExceptionHandler;
import de.maxhenkel.voicechat.screenshare.ScreenTileDecoder;
import de.maxhenkel.voicechat.voice.common.ScreenFramePacket;
import net.minecraft.client.renderer.texture.TextureResources;
import org.lwjgl.system.MemoryUtil;

import javax.annotation.Nullable;
import java.nio.IntBuffer;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

public class ScreenShareViewer {

    private static final int QUEUE_CAPACITY = 2048;

    private final UUID owner;
    private final ScreenTileDecoder decoder;
    private final BlockingQueue<ScreenFramePacket> queue;
    private final DecodeThread decodeThread;
    @Nullable
    private NativeImage image;
    @Nullable
    private TextureResources texture;
    private volatile boolean hasFrame;

    public ScreenShareViewer(UUID owner, int maxWidth, int maxHeight) {
        this.owner = owner;
        this.decoder = new ScreenTileDecoder(maxWidth, maxHeight);
        this.queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
        this.decodeThread = new DecodeThread();
        this.decodeThread.start();
    }

    public UUID getOwner() {
        return owner;
    }

    public void offer(ScreenFramePacket fragment) {
        queue.offer(fragment);
    }

    public int pollLossPermille() {
        return decodeThread.pollLoss();
    }

    public boolean pollKeyframeRequest() {
        return decoder.pollKeyframeRequest();
    }

    public boolean hasFrame() {
        return hasFrame;
    }

    @Nullable
    public TextureResources updateTexture() {
        decoder.copyIfDirty(this::upload);
        return texture;
    }

    public int getWidth() {
        return image == null ? 0 : image.getWidth();
    }

    public int getHeight() {
        return image == null ? 0 : image.getHeight();
    }

    private void upload(int[] argb, int width, int height) {
        if (image == null || image.getWidth() != width || image.getHeight() != height) {
            releaseTexture();
            image = new NativeImage(width, height, false);
            copyPixels(argb, image);
            texture = TextureResources.from2dImage(() -> "voicechat_screen_share_" + owner, image, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
        } else {
            copyPixels(argb, image);
            image.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), texture.texture());
        }
        hasFrame = true;
    }

    private static void copyPixels(int[] argb, NativeImage target) {
        int size = target.getWidth() * target.getHeight();
        IntBuffer buffer = MemoryUtil.memIntBuffer(target.getPointer(), size);
        for (int i = 0; i < size; i++) {
            int pixel = argb[i];
            buffer.put(i, 0xFF000000 | (pixel & 0xFF) << 16 | (pixel & 0xFF00) | (pixel >> 16) & 0xFF);
        }
    }

    private void releaseTexture() {
        if (texture != null) {
            texture.close();
            texture = null;
        }
        if (image != null) {
            image.close();
            image = null;
        }
    }

    public void close() {
        decodeThread.close();
        queue.clear();
        RenderSystem.assertOnRenderThread();
        releaseTexture();
    }

    private class DecodeThread extends Thread {

        private volatile boolean running;
        private volatile int pendingLoss;

        private DecodeThread() {
            running = true;
            setDaemon(true);
            setName("VoiceChatScreenShareDecodeThread");
            setPriority(Thread.NORM_PRIORITY - 1);
            setUncaughtExceptionHandler(new VoicechatUncaughtExceptionHandler());
        }

        @Override
        public void run() {
            long lastLossSample = System.nanoTime();
            try {
                while (running) {
                    ScreenFramePacket fragment = queue.poll(100, TimeUnit.MILLISECONDS);
                    long now = System.nanoTime();
                    if (fragment != null) {
                        decoder.accept(fragment, now);
                    }
                    if (now - lastLossSample > 2_000_000_000L) {
                        pendingLoss = Math.max(pendingLoss, decoder.pollLossPermille());
                        lastLossSample = now;
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                Voicechat.LOGGER.error("Screen share decoder failed", e);
            } finally {
                decoder.close();
            }
        }

        private int pollLoss() {
            int loss = pendingLoss;
            pendingLoss = 0;
            return loss;
        }

        private void close() {
            running = false;
            interrupt();
        }
    }

}
