package de.maxhenkel.voicechat.screenshare;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FrameScalerTest {

    @Test
    void cropWithoutScalingCopiesRegion() {
        int[] source = {
                1, 2, 3, 4,
                5, 6, 7, 8,
                9, 10, 11, 12
        };
        int[] result = new FrameScaler().scale(source, 4, 1, 1, 2, 2, 2, 2);
        assertArrayEquals(new int[]{6, 7, 10, 11}, result);
    }

    @Test
    void downscaleAveragesBlocks() {
        int[] source = {
                0xFF000000, 0xFF0000FF,
                0xFF0000FF, 0xFF000000
        };
        int[] result = new FrameScaler().scale(source, 2, 0, 0, 2, 2, 1, 1);
        assertEquals(0xFF00007F, result[0]);
    }

    @Test
    void fitSizeKeepsAspectRatio() {
        assertArrayEquals(new int[]{1280, 720}, FrameScaler.fitSize(2560, 1440, 1280, 720, 1D));
        assertArrayEquals(new int[]{640, 360}, FrameScaler.fitSize(2560, 1440, 1280, 720, 0.5D));
        assertArrayEquals(new int[]{800, 600}, FrameScaler.fitSize(800, 600, 1920, 1080, 1D));
    }

    @Test
    void cropOutsideSourceRejected() {
        assertThrows(IllegalArgumentException.class, () -> new FrameScaler().scale(new int[4], 2, 1, 1, 2, 2, 1, 1));
    }

}
