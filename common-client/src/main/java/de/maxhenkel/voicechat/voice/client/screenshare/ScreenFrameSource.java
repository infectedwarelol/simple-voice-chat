package de.maxhenkel.voicechat.voice.client.screenshare;

import net.minecraft.client.renderer.texture.TextureResources;

import javax.annotation.Nullable;

public interface ScreenFrameSource {

    @Nullable
    TextureResources updateTexture();

    boolean hasFrame();

    int getWidth();

    int getHeight();

}
