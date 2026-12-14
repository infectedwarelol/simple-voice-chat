package de.maxhenkel.voicechat.voice.server;

import java.util.function.LongSupplier;

public class ByteBudget {

    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    private final LongSupplier clock;
    private long bytesPerSecond;
    private double available;
    private long lastRefillNanos;

    public ByteBudget(long bytesPerSecond) {
        this(bytesPerSecond, System::nanoTime);
    }

    public ByteBudget(long bytesPerSecond, LongSupplier clock) {
        this.clock = clock;
        this.bytesPerSecond = Math.max(1L, bytesPerSecond);
        this.available = this.bytesPerSecond;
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

    private void refill() {
        long now = clock.getAsLong();
        long elapsed = now - lastRefillNanos;
        if (elapsed <= 0L) {
            return;
        }
        lastRefillNanos = now;
        available = Math.min(bytesPerSecond, available + (double) bytesPerSecond * elapsed / NANOS_PER_SECOND);
    }

}
