package de.maxhenkel.voicechat.screenshare;

import de.maxhenkel.voicechat.voice.common.ScreenFramePacket;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class ScreenFragmenter {

    private ScreenFragmenter() {

    }

    public static List<ScreenFramePacket> fragment(byte[] unit, int unitId, boolean keyframe) {
        int size = ScreenFramePacket.MAX_FRAGMENT_PAYLOAD_SIZE;
        int count = Math.max(1, (unit.length + size - 1) / size);
        if (count > ScreenFramePacket.MAX_FRAGMENT_COUNT) {
            throw new IllegalArgumentException("Unit too large (%s bytes)".formatted(unit.length));
        }
        List<ScreenFramePacket> fragments = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            int from = index * size;
            int to = Math.min(unit.length, from + size);
            fragments.add(new ScreenFramePacket(unitId, index, count, keyframe, Arrays.copyOfRange(unit, from, to)));
        }
        return fragments;
    }

}
