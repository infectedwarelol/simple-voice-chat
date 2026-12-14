package de.maxhenkel.voicechat.voice.client.screenshare.capture;

public interface CaptureBackend extends AutoCloseable {

    RawFrame grab() throws CaptureException;

    @Override
    void close();

    record RawFrame(int[] argb, int width, int height, int stride) {
    }

}
