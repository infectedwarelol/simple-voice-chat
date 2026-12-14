package de.maxhenkel.voicechat.voice.client.screenshare;

import de.maxhenkel.voicechat.Voicechat;
import de.maxhenkel.voicechat.debug.VoicechatUncaughtExceptionHandler;
import de.maxhenkel.voicechat.screenshare.AdaptiveQuality;
import de.maxhenkel.voicechat.screenshare.ScreenFragmenter;
import de.maxhenkel.voicechat.screenshare.ScreenTileEncoder;
import de.maxhenkel.voicechat.voice.client.ClientVoicechatConnection;
import de.maxhenkel.voicechat.voice.common.ScreenFramePacket;
import de.maxhenkel.voicechat.voice.server.ByteBudget;

import javax.annotation.Nullable;
import java.awt.Rectangle;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

public class ScreenSharingSession extends Thread {

    private static final int LOSS_STEP_DOWN_PERMILLE = 50;
    private static final long STEP_UP_DELAY_NANOS = 10_000_000_000L;
    private static final long KEYFRAME_INTERVAL_NANOS = 30_000_000_000L;
    private static final int FRAGMENT_OVERHEAD_BYTES = 64;
    private static final int MAX_CONSECUTIVE_DROPS = 3;
    private static final long BITS_PER_BYTE = 8L;

    private final ScreenCaptureSource source;
    private final int displayIndex;
    @Nullable
    private final Rectangle region;
    private final BiConsumer<Integer, Integer> startListener;
    private final LocalScreenPreview preview;
    private final Supplier<ClientVoicechatConnection> connectionSupplier;
    private final int maxWidth;
    private final int maxHeight;
    private final int targetFps;
    private final ByteBudget budget;
    private final float jpegQuality;
    private final AtomicBoolean keyframeRequested;
    private final AtomicReference<Exception> failure;
    private volatile boolean running;
    private volatile boolean paused;
    private volatile int measuredFps;
    private volatile double scale;
    private volatile float qualityFactor;
    private final AdaptiveQuality adaptiveQuality;
    private volatile long lastStepDownNanos;
    private int frameSequence;
    private int unitId;
    private long lastKeyframeNanos;

    public ScreenSharingSession(ScreenCaptureSource source, int displayIndex, @Nullable Rectangle region, BiConsumer<Integer, Integer> startListener, Supplier<ClientVoicechatConnection> connectionSupplier, int maxWidth, int maxHeight, int fps, int bitrateKbps, float jpegQuality) {
        this.source = source;
        this.displayIndex = displayIndex;
        this.region = region == null ? null : new Rectangle(region);
        this.startListener = startListener;
        this.preview = new LocalScreenPreview();
        this.connectionSupplier = connectionSupplier;
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
        this.targetFps = Math.max(1, fps);
        this.adaptiveQuality = new AdaptiveQuality();
        this.qualityFactor = 1F;
        this.scale = 1D;
        this.jpegQuality = jpegQuality;
        this.budget = new ByteBudget(bitrateKbps * 1000L / BITS_PER_BYTE);
        this.keyframeRequested = new AtomicBoolean(true);
        this.failure = new AtomicReference<>();
        this.running = true;
        this.lastStepDownNanos = System.nanoTime();
        setDaemon(true);
        setName("VoiceChatScreenShareCaptureThread");
        setPriority(Thread.NORM_PRIORITY - 1);
        setUncaughtExceptionHandler(new VoicechatUncaughtExceptionHandler());
    }

    @Override
    public void run() {
        int consecutiveDrops = 0;
        float encoderQuality = jpegQuality;
        long fpsWindowStart = System.nanoTime();
        int framesInWindow = 0;
        long nextFrameNanos = System.nanoTime();
        try (ScreenCapture capture = ScreenCapture.open(source, displayIndex, region, () -> !running);
             ScreenTileEncoder encoder = new ScreenTileEncoder(jpegQuality)) {
            ScreenCapture.CapturedFrame firstFrame = capture.capture(maxWidth, maxHeight, 1D);
            if (!running) {
                return;
            }
            preview.offer(firstFrame.argb(), firstFrame.width(), firstFrame.height());
            startListener.accept(firstFrame.width(), firstFrame.height());
            while (running) {
                long frameStart = System.nanoTime();
                if (paused) {
                    sleepNanos(100_000_000L);
                    continue;
                }
                ClientVoicechatConnection connection = connectionSupplier.get();
                if (connection == null || !connection.isInitialized()) {
                    sleepNanos(250_000_000L);
                    continue;
                }
                stepUpIfStable(frameStart);
                float appliedQuality = jpegQuality * qualityFactor;
                if (appliedQuality != encoderQuality) {
                    encoder.setQuality(appliedQuality);
                    encoderQuality = appliedQuality;
                }
                boolean keyframe = keyframeRequested.getAndSet(false) || frameStart - lastKeyframeNanos > KEYFRAME_INTERVAL_NANOS;
                ScreenCapture.CapturedFrame frame = capture.capture(maxWidth, maxHeight, scale);
                preview.offer(frame.argb(), frame.width(), frame.height());
                List<byte[]> units = encoder.encode(frame.argb(), frame.width(), frame.height(), frameSequence++, keyframe);
                int size = estimateSize(units);
                boolean sendable;
                if (keyframe && !budget.isInDebt()) {
                    budget.forceConsume(size);
                    sendable = true;
                } else {
                    sendable = budget.tryConsume(size);
                }
                if (sendable) {
                    framesInWindow++;
                    send(connection, units, keyframe);
                    encoder.commit();
                    if (keyframe) {
                        lastKeyframeNanos = frameStart;
                    }
                    consecutiveDrops = 0;
                } else {
                    if (keyframe) {
                        keyframeRequested.set(true);
                    }
                    if (!budget.isInDebt() && ++consecutiveDrops >= MAX_CONSECUTIVE_DROPS) {
                        stepDown(frameStart);
                        consecutiveDrops = 0;
                    }
                }
                long now = System.nanoTime();
                if (now - fpsWindowStart >= 1_000_000_000L) {
                    measuredFps = (int) Math.round(framesInWindow * 1_000_000_000D / (now - fpsWindowStart));
                    framesInWindow = 0;
                    fpsWindowStart = now;
                }
                long period = 1_000_000_000L / targetFps;
                nextFrameNanos += period;
                if (nextFrameNanos < now - period) {
                    nextFrameNanos = now;
                }
                sleepNanos(nextFrameNanos - now);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            if (running) {
                Voicechat.LOGGER.error("Screen share capture failed", e);
                failure.set(e);
            }
        } finally {
            running = false;
        }
    }

    private static int estimateSize(List<byte[]> units) {
        int size = 0;
        for (byte[] unit : units) {
            int fragments = Math.max(1, (unit.length + ScreenFramePacket.MAX_FRAGMENT_PAYLOAD_SIZE - 1) / ScreenFramePacket.MAX_FRAGMENT_PAYLOAD_SIZE);
            size += unit.length + fragments * FRAGMENT_OVERHEAD_BYTES;
        }
        return size;
    }

    private void send(ClientVoicechatConnection connection, List<byte[]> units, boolean keyframe) {
        for (byte[] unit : units) {
            for (ScreenFramePacket fragment : ScreenFragmenter.fragment(unit, unitId++, keyframe)) {
                if (!connection.sendScreenToServer(fragment)) {
                    return;
                }
            }
        }
    }

    private static void sleepNanos(long nanos) throws InterruptedException {
        if (nanos > 0L) {
            Thread.sleep(nanos / 1_000_000L, (int) (nanos % 1_000_000L));
        }
    }

    public void onFeedback(int lossPermille, boolean keyframe) {
        if (keyframe) {
            keyframeRequested.set(true);
        }
        if (lossPermille >= LOSS_STEP_DOWN_PERMILLE) {
            stepDown(System.nanoTime());
        }
    }

    private void stepDown(long now) {
        lastStepDownNanos = now;
        synchronized (adaptiveQuality) {
            adaptiveQuality.stepDown();
            scale = adaptiveQuality.getScale();
            qualityFactor = adaptiveQuality.getQualityFactor();
        }
    }

    private void stepUpIfStable(long now) {
        if (now - lastStepDownNanos < STEP_UP_DELAY_NANOS) {
            return;
        }
        lastStepDownNanos = now;
        synchronized (adaptiveQuality) {
            adaptiveQuality.stepUp();
            scale = adaptiveQuality.getScale();
            qualityFactor = adaptiveQuality.getQualityFactor();
        }
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
        if (!paused) {
            keyframeRequested.set(true);
        }
    }

    public boolean isPaused() {
        return paused;
    }

    public boolean isRunning() {
        return running;
    }

    @Nullable
    public Exception pollFailure() {
        return failure.getAndSet(null);
    }

    public LocalScreenPreview getPreview() {
        return preview;
    }

    public int getCurrentFps() {
        return measuredFps;
    }

    public double getCurrentScale() {
        return scale;
    }

    public void close() {
        running = false;
        interrupt();
    }

}
