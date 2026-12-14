package de.maxhenkel.voicechat.voice.client.screenshare;

import net.minecraft.resources.Identifier;

import javax.annotation.Nullable;

public interface ScreenFrameSource {

    @Nullable
    Identifier updateTexture();

    boolean hasFrame();

    int getWidth();

    int getHeight();

}
