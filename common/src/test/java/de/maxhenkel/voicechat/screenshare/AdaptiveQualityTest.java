package de.maxhenkel.voicechat.screenshare;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdaptiveQualityTest {

    @Test
    void lowersScaleBeforeQuality() {
        AdaptiveQuality quality = new AdaptiveQuality();
        quality.stepDown();
        assertTrue(quality.getScale() < 1D);
        assertEquals(1F, quality.getQualityFactor());
    }

    @Test
    void bottomsOutAtLimits() {
        AdaptiveQuality quality = new AdaptiveQuality();
        for (int i = 0; i < 100; i++) {
            quality.stepDown();
        }
        assertEquals(AdaptiveQuality.MIN_SCALE, quality.getScale());
        assertEquals(AdaptiveQuality.MIN_QUALITY_FACTOR, quality.getQualityFactor());
        assertFalse(quality.stepDown());
    }

    @Test
    void restoresQualityBeforeScale() {
        AdaptiveQuality quality = new AdaptiveQuality();
        for (int i = 0; i < 100; i++) {
            quality.stepDown();
        }
        quality.stepUp();
        assertTrue(quality.getQualityFactor() > AdaptiveQuality.MIN_QUALITY_FACTOR);
        assertEquals(AdaptiveQuality.MIN_SCALE, quality.getScale());
        for (int i = 0; i < 100; i++) {
            quality.stepUp();
        }
        assertEquals(1D, quality.getScale());
        assertEquals(1F, quality.getQualityFactor());
    }

}
