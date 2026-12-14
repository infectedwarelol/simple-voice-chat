package de.maxhenkel.voicechat.voice.client.screenshare;

import de.maxhenkel.voicechat.Voicechat;
import de.maxhenkel.voicechat.debug.VoicechatUncaughtExceptionHandler;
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
    private static final int MIN_FPS = 2;
    private static final double MIN_SCALE = 0.4D;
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
    private volatile int fps;
    private volatile double scale;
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
        this.targetFps = Math.max(MIN_FPS, fps);
        this.fps = this.targetFps;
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
                sleepNanos(1_000_000_000L / fps - (System.nanoTime() - frameStart));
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
        if (scale > MIN_SCALE) {
            scale = Math.max(MIN_SCALE, scale * 0.85D);
        } else if (fps > MIN_FPS) {
            fps = Math.max(MIN_FPS, fps * 3 / 4);
        }
    }

    private void stepUpIfStable(long now) {
        if (now - lastStepDownNanos < STEP_UP_DELAY_NANOS) {
            return;
        }
        lastStepDownNanos = now;
        if (fps < targetFps) {
            fps = Math.min(targetFps, fps + 1);
        } else if (scale < 1D) {
            scale = Math.min(1D, scale / 0.85D);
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
        return fps;
    }

    public double getCurrentScale() {
        return scale;
    }

    public void close() {
        running = false;
        interrupt();
    }

}
