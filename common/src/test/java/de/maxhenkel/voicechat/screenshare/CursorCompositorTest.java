package de.maxhenkel.voicechat.screenshare;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class CursorCompositorTest {

    @Test
    void opaqueCursorReplacesPixels() {
        int[] frame = new int[9];
        CursorCompositor.blendPremultiplied(frame, 3, 3, 3, new int[]{0xFFFFFFFF}, 1, 1, 1, 1);
        assertEquals(0xFFFFFFFF, frame[4]);
        assertEquals(0, frame[0]);
    }

    @Test
    void transparentCursorKeepsPixels() {
        int[] frame = {0xFF102030};
        CursorCompositor.blendPremultiplied(frame, 1, 1, 1, new int[]{0x00FFFFFF}, 1, 1, 0, 0);
        assertEquals(0xFF102030, frame[0]);
    }

    @Test
    void halfAlphaBlendsPremultiplied() {
        int[] frame = {0xFF000000 | 200 << 16};
        CursorCompositor.blendPremultiplied(frame, 1, 1, 1, new int[]{0x80000000}, 1, 1, 0, 0);
        assertEquals(0xFF000000 | (200 * 127 / 255) << 16, frame[0]);
    }

    @Test
    void cursorOutsideFrameIsClipped() {
        int[] frame = new int[4];
        CursorCompositor.blendPremultiplied(frame, 2, 2, 2, new int[]{0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF}, 2, 2, 1, 1);
        assertArrayEquals(new int[]{0, 0, 0, 0xFFFFFFFF}, frame);
    }

}
