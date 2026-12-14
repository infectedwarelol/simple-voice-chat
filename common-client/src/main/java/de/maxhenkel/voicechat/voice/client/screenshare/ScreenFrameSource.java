package de.maxhenkel.voicechat.voice.client.screenshare;

import net.minecraft.client.renderer.texture.DynamicTexture;

import javax.annotation.Nullable;

public interface ScreenFrameSource {

    @Nullable
    DynamicTexture updateTexture();

    boolean hasFrame();

    int getWidth();

    int getHeight();

}
