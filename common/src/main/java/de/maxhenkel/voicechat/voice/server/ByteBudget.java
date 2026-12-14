package de.maxhenkel.voicechat.voice.server;

import java.util.function.LongSupplier;

public class ByteBudget {

    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    private final LongSupplier clock;
    private final double burstSeconds;
    private long bytesPerSecond;
    private double available;
    private long lastRefillNanos;

    public ByteBudget(long bytesPerSecond) {
        this(bytesPerSecond, 1D, System::nanoTime);
    }

    public ByteBudget(long bytesPerSecond, double burstSeconds) {
        this(bytesPerSecond, burstSeconds, System::nanoTime);
    }

    public ByteBudget(long bytesPerSecond, LongSupplier clock) {
        this(bytesPerSecond, 1D, clock);
    }

    public ByteBudget(long bytesPerSecond, double burstSeconds, LongSupplier clock) {
        this.clock = clock;
        this.burstSeconds = Math.max(1D, burstSeconds);
        this.bytesPerSecond = Math.max(1L, bytesPerSecond);
        this.available = this.bytesPerSecond * this.burstSeconds;
        this.lastRefillNanos = clock.getAsLong();
    }

    public void setBytesPerSecond(long bytesPerSecond) {
        this.bytesPerSecond = Math.max(1L, bytesPerSecond);
    }

    public boolean tryConsume(int bytes) {
        refill();
        if (available < bytes) {
            return false;
        }
        available -= bytes;
        return true;
    }

    public void forceConsume(int bytes) {
        refill();
        available -= bytes;
    }

    public boolean isInDebt() {
        refill();
        return available < 0D;
    }

    private void refill() {
        long now = clock.getAsLong();
        long elapsed = now - lastRefillNanos;
        if (elapsed <= 0L) {
            return;
        }
        lastRefillNanos = now;
        available = Math.min(bytesPerSecond * burstSeconds, available + (double) bytesPerSecond * elapsed / NANOS_PER_SECOND);
    }

}
