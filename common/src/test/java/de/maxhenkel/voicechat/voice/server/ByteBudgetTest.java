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

    @Test
    void forcedConsumeCreatesDebtThatBlocksUntilRepaid() {
        AtomicLong clock = new AtomicLong();
        ByteBudget budget = new ByteBudget(1000L, clock::get);
        budget.forceConsume(2500);
        assertTrue(budget.isInDebt());
        assertFalse(budget.tryConsume(1));
        clock.addAndGet(2_000_000_000L);
        assertFalse(budget.isInDebt());
        assertTrue(budget.tryConsume(1));
    }

    @Test
    void burstSecondsRaisesCap() {
        AtomicLong clock = new AtomicLong();
        ByteBudget budget = new ByteBudget(1000L, 4D, clock::get);
        assertTrue(budget.tryConsume(4000));
        assertFalse(budget.tryConsume(1));
    }

}
