package de.maxhenkel.voicechat.voice.common;

import net.minecraft.network.FriendlyByteBuf;

public class ScreenFramePacket implements Packet<ScreenFramePacket> {

    public static final int MAX_FRAGMENT_PAYLOAD_SIZE = 1100;
    public static final int MAX_FRAGMENT_COUNT = 4096;

    private int frameId;
    private int fragmentIndex;
    private int fragmentCount;
    private boolean keyframe;
    private byte[] data;

    public ScreenFramePacket(int frameId, int fragmentIndex, int fragmentCount, boolean keyframe, byte[] data) {
        this.frameId = frameId;
        this.fragmentIndex = fragmentIndex;
        this.fragmentCount = fragmentCount;
        this.keyframe = keyframe;
        this.data = data;
    }

    public ScreenFramePacket() {

    }

    @Override
    public long getTTL() {
        return 500L;
    }

    public int getFrameId() {
        return frameId;
    }

    public int getFragmentIndex() {
        return fragmentIndex;
    }

    public int getFragmentCount() {
        return fragmentCount;
    }

    public boolean isKeyframe() {
        return keyframe;
    }

    public byte[] getData() {
        return data;
    }

    public boolean isValid() {
        return fragmentCount > 0
                && fragmentCount <= MAX_FRAGMENT_COUNT
                && fragmentIndex >= 0
                && fragmentIndex < fragmentCount
                && data != null
                && data.length <= MAX_FRAGMENT_PAYLOAD_SIZE;
    }

    @Override
    public ScreenFramePacket fromBytes(FriendlyByteBuf buf) {
        ScreenFramePacket packet = new ScreenFramePacket();
        packet.frameId = buf.readInt();
        packet.fragmentIndex = buf.readUnsignedShort();
        packet.fragmentCount = buf.readUnsignedShort();
        packet.keyframe = buf.readBoolean();
        packet.data = buf.readByteArray(MAX_FRAGMENT_PAYLOAD_SIZE);
        return packet;
    }

    @Override
    public void toBytes(FriendlyByteBuf buf) {
        buf.writeInt(frameId);
        buf.writeShort(fragmentIndex);
        buf.writeShort(fragmentCount);
        buf.writeBoolean(keyframe);
        buf.writeByteArray(data);
    }
}
