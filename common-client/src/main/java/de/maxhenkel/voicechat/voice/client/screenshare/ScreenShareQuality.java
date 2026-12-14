package de.maxhenkel.voicechat.voice.client.screenshare;

import net.minecraft.network.chat.Component;

public enum ScreenShareQuality {

    LOW(854, 480, 60, 6000, 0.45F),
    MEDIUM(1280, 720, 60, 12000, 0.6F),
    HIGH(1920, 1080, 60, 20000, 0.7F);

    private final int width;
    private final int height;
    private final int fps;
    private final int bitrateKbps;
    private final float jpegQuality;

    ScreenShareQuality(int width, int height, int fps, int bitrateKbps, float jpegQuality) {
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.bitrateKbps = bitrateKbps;
        this.jpegQuality = jpegQuality;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public int getFps() {
        return fps;
    }

    public int getBitrateKbps() {
        return bitrateKbps;
    }

    public float getJpegQuality() {
        return jpegQuality;
    }

    public Component getTranslation() {
        return Component.translatable("gui.voicechat.screen_share.quality." + name().toLowerCase());
    }

    public ScreenShareQuality next() {
        ScreenShareQuality[] values = values();
        return values[(ordinal() + 1) % values.length];
    }

}
