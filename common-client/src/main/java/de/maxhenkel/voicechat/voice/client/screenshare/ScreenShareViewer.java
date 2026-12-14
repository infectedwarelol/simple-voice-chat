package de.maxhenkel.voicechat.voice.client.screenshare;

import com.mojang.blaze3d.systems.RenderSystem;
import de.maxhenkel.voicechat.Voicechat;
import de.maxhenkel.voicechat.debug.VoicechatUncaughtExceptionHandler;
import de.maxhenkel.voicechat.screenshare.ScreenTileDecoder;
import de.maxhenkel.voicechat.voice.common.ScreenFramePacket;
import net.minecraft.client.renderer.texture.TextureResources;

import javax.annotation.Nullable;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

public class ScreenShareViewer implements ScreenFrameSource {

    private static final int QUEUE_CAPACITY = 2048;

    private final UUID owner;
    private final ScreenTileDecoder decoder;
    private final BlockingQueue<ScreenFramePacket> queue;
    private final DecodeThread decodeThread;
    private final ScreenTexture texture;
    private volatile boolean hasFrame;

    public ScreenShareViewer(UUID owner, int maxWidth, int maxHeight) {
        this.owner = owner;
        this.decoder = new ScreenTileDecoder(maxWidth, maxHeight);
        this.queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
        this.texture = new ScreenTexture("voicechat_screen_share_" + owner);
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

    @Override
    public boolean hasFrame() {
        return hasFrame;
    }

    @Nullable
    @Override
    public TextureResources updateTexture() {
        decoder.copyIfDirty(this::upload);
        return texture.getTexture();
    }

    @Override
    public int getWidth() {
        return texture.getWidth();
    }

    @Override
    public int getHeight() {
        return texture.getHeight();
    }

    private void upload(int[] argb, int width, int height) {
        texture.upload(argb, width, height);
        hasFrame = true;
    }

    public void close() {
        decodeThread.close();
        queue.clear();
        RenderSystem.assertOnRenderThread();
        texture.close();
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
