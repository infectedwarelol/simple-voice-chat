package de.maxhenkel.voicechat.voice.common;

import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

public class ScreenRelayPacket implements Packet<ScreenRelayPacket> {

    private UUID owner;
    private ScreenFramePacket frame;

    public ScreenRelayPacket(UUID owner, ScreenFramePacket frame) {
        this.owner = owner;
        this.frame = frame;
    }

    public ScreenRelayPacket() {

    }

    @Override
    public long getTTL() {
        return 500L;
    }

    public UUID getOwner() {
        return owner;
    }

    public ScreenFramePacket getFrame() {
        return frame;
    }

    @Override
    public ScreenRelayPacket fromBytes(FriendlyByteBuf buf) {
        ScreenRelayPacket packet = new ScreenRelayPacket();
        packet.owner = buf.readUUID();
        packet.frame = new ScreenFramePacket().fromBytes(buf);
        return packet;
    }

    @Override
    public void toBytes(FriendlyByteBuf buf) {
        buf.writeUUID(owner);
        frame.toBytes(buf);
    }
}
