package de.maxhenkel.voicechat.voice.client.screenshare;

import net.minecraft.network.chat.Component;

public enum ScreenCaptureSource {

    DISPLAY, REGION, WINDOW;

    public Component getTranslation() {
        return Component.translatable("gui.voicechat.screen_share.source." + name().toLowerCase());
    }

    public ScreenCaptureSource next() {
        ScreenCaptureSource[] values = values();
        return values[(ordinal() + 1) % values.length];
    }

}
