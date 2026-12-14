package de.maxhenkel.voicechat.screenshare;

import de.maxhenkel.voicechat.voice.common.ScreenFramePacket;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScreenCodecTest {

    private static final int WIDTH = 200;
    private static final int HEIGHT = 130;
    private static final int TILE_COUNT = 4 * 3;

    private static int[] solidFrame(int color) {
        int[] pixels = new int[WIDTH * HEIGHT];
        java.util.Arrays.fill(pixels, color);
        return pixels;
    }

    private static void deliver(ScreenTileDecoder decoder, List<byte[]> units, int firstUnitId, boolean keyframe) {
        int unitId = firstUnitId;
        for (byte[] unit : units) {
            for (ScreenFramePacket fragment : ScreenFragmenter.fragment(unit, unitId++, keyframe)) {
                decoder.accept(fragment, 0L);
            }
        }
    }

    private static int sampleCenter(ScreenTileDecoder decoder) {
        int[] result = new int[1];
        decoder.copyIfDirty((argb, width, height) -> result[0] = argb[(height / 2) * width + width / 2]);
        return result[0];
    }

    private static boolean close(int expected, int actual) {
        for (int shift = 0; shift <= 16; shift += 8) {
            if (Math.abs(((expected >> shift) & 0xFF) - ((actual >> shift) & 0xFF)) > 12) {
                return false;
            }
        }
        return true;
    }

    @Test
    void keyframeEncodesEveryTileIncludingEdges() throws IOException {
        try (ScreenTileEncoder encoder = new ScreenTileEncoder(0.8F); ScreenTileDecoder decoder = new ScreenTileDecoder(1920, 1080)) {
            List<byte[]> units = encoder.encode(solidFrame(0xFF3366CC), WIDTH, HEIGHT, 1, true);
            assertEquals(TILE_COUNT, units.size());
            deliver(decoder, units, 0, true);
            assertEquals(WIDTH, decoder.getWidth());
            assertEquals(HEIGHT, decoder.getHeight());
            assertTrue(close(0x3366CC, sampleCenter(decoder)));
        }
    }

    @Test
    void unchangedFrameOnlySendsRefreshTiles() throws IOException {
        try (ScreenTileEncoder encoder = new ScreenTileEncoder(0.8F)) {
            int[] frame = solidFrame(0xFF101010);
            encoder.encode(frame, WIDTH, HEIGHT, 1, true);
            encoder.commit();
            assertEquals(2, encoder.encode(frame, WIDTH, HEIGHT, 2, false).size());
        }
    }

    @Test
    void changedRegionSendsOnlyAffectedTiles() throws IOException {
        try (ScreenTileEncoder encoder = new ScreenTileEncoder(0.8F)) {
            int[] frame = solidFrame(0xFF101010);
            encoder.encode(frame, WIDTH, HEIGHT, 1, true);
            encoder.commit();
            encoder.encode(frame, WIDTH, HEIGHT, 2, false);
            encoder.commit();
            frame[0] = 0xFFFFFFFF;
            List<byte[]> units = encoder.encode(frame, WIDTH, HEIGHT, 3, false);
            assertTrue(units.size() <= 3);
        }
    }

    @Test
    void uncommittedFrameIsResentInFull() throws IOException {
        try (ScreenTileEncoder encoder = new ScreenTileEncoder(0.8F)) {
            int[] frame = solidFrame(0xFF101010);
            encoder.encode(frame, WIDTH, HEIGHT, 1, true);
            assertEquals(TILE_COUNT, encoder.encode(frame, WIDTH, HEIGHT, 2, false).size());
        }
    }

    @Test
    void staleTileDoesNotOverwriteNewerTile() throws IOException {
        try (ScreenTileEncoder encoder = new ScreenTileEncoder(0.9F); ScreenTileDecoder decoder = new ScreenTileDecoder(1920, 1080)) {
            List<byte[]> older = encoder.encode(solidFrame(0xFFFF0000), WIDTH, HEIGHT, 1, true);
            List<byte[]> newer = encoder.encode(solidFrame(0xFF0000FF), WIDTH, HEIGHT, 2, true);
            deliver(decoder, newer, 0, true);
            deliver(decoder, older, 100, true);
            assertTrue(close(0x0000FF, sampleCenter(decoder)));
        }
    }

    @Test
    void missingFragmentCountsAsLossAfterTimeout() throws IOException {
        try (ScreenTileEncoder encoder = new ScreenTileEncoder(1F); ScreenTileDecoder decoder = new ScreenTileDecoder(1920, 1080)) {
            int[] noise = new int[WIDTH * HEIGHT];
            java.util.Random random = new java.util.Random(42);
            for (int i = 0; i < noise.length; i++) {
                noise[i] = 0xFF000000 | random.nextInt(0xFFFFFF);
            }
            byte[] unit = encoder.encode(noise, WIDTH, HEIGHT, 1, true).getFirst();
            List<ScreenFramePacket> fragments = ScreenFragmenter.fragment(unit, 7, true);
            assertTrue(fragments.size() > 1);
            decoder.accept(fragments.getFirst(), 0L);
            decoder.accept(new ScreenFramePacket(8, 0, 2, false, new byte[0]), 2_000_000_000L);
            assertFalse(decoder.copyIfDirty((argb, width, height) -> {
            }));
            assertTrue(decoder.pollLossPermille() > 0);
        }
    }

    @Test
    void oversizedFrameRejected() throws IOException {
        try (ScreenTileEncoder encoder = new ScreenTileEncoder(0.5F); ScreenTileDecoder decoder = new ScreenTileDecoder(100, 100)) {
            deliver(decoder, encoder.encode(solidFrame(0xFF00FF00), WIDTH, HEIGHT, 1, true), 0, true);
            assertEquals(0, decoder.getWidth());
        }
    }

    @Test
    void garbageUnitIgnored() {
        try (ScreenTileDecoder decoder = new ScreenTileDecoder(1920, 1080)) {
            byte[] garbage = new byte[64];
            java.util.Arrays.fill(garbage, (byte) 0x7F);
            decoder.accept(new ScreenFramePacket(1, 0, 1, true, garbage), 0L);
            assertEquals(0, decoder.getWidth());
        }
    }

}
