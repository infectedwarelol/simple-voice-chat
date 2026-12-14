package de.maxhenkel.voicechat.voice.server;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ByteBudgetTest {

    @Test
    void dropsWhenExhaustedAndRefillsOverTime() {
        AtomicLong clock = new AtomicLong();
        ByteBudget budget = new ByteBudget(1000L, clock::get);
        assertTrue(budget.tryConsume(1000));
        assertFalse(budget.tryConsume(1));
        clock.addAndGet(500_000_000L);
        assertTrue(budget.tryConsume(500));
        assertFalse(budget.tryConsume(1));
    }

    @Test
    void burstNeverExceedsOneSecond() {
        AtomicLong clock = new AtomicLong();
        ByteBudget budget = new ByteBudget(1000L, clock::get);
        clock.addAndGet(10_000_000_000L);
        assertTrue(budget.tryConsume(1000));
        assertFalse(budget.tryConsume(1));
    }

}
