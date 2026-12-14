package de.maxhenkel.voicechat.voice.client.screenshare.capture;

final class PixelFormats {

    private PixelFormats() {
    }

    static void swapRedBlue(int[] pixels) {
        for (int i = 0; i < pixels.length; i++) {
            int pixel = pixels[i];
            pixels[i] = (pixel & 0xFF00FF00) | ((pixel >> 16) & 0xFF) | ((pixel & 0xFF) << 16);
        }
    }

}
