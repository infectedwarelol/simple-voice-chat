package de.maxhenkel.voicechat.screenshare;

public class AdaptiveQuality {

    public static final double MIN_SCALE = 0.25D;
    public static final float MIN_QUALITY_FACTOR = 0.5F;
    private static final double SCALE_STEP = 0.85D;
    private static final float QUALITY_STEP = 0.85F;

    private double scale;
    private float qualityFactor;

    public AdaptiveQuality() {
        this.scale = 1D;
        this.qualityFactor = 1F;
    }

    public boolean stepDown() {
        if (scale > MIN_SCALE) {
            scale = Math.max(MIN_SCALE, scale * SCALE_STEP);
            return true;
        }
        if (qualityFactor > MIN_QUALITY_FACTOR) {
            qualityFactor = Math.max(MIN_QUALITY_FACTOR, qualityFactor * QUALITY_STEP);
            return true;
        }
        return false;
    }

    public boolean stepUp() {
        if (qualityFactor < 1F) {
            qualityFactor = Math.min(1F, qualityFactor / QUALITY_STEP);
            return true;
        }
        if (scale < 1D) {
            scale = Math.min(1D, scale / SCALE_STEP);
            return true;
        }
        return false;
    }

    public double getScale() {
        return scale;
    }

    public float getQualityFactor() {
        return qualityFactor;
    }

}
