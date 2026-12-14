package de.maxhenkel.voicechat.net;

import de.maxhenkel.voicechat.Voicechat;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public class ScreenShareHelloPacket implements Packet<ScreenShareHelloPacket> {

    public static final CustomPacketPayload.Type<ScreenShareHelloPacket> SCREEN_SHARE_HELLO = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(Voicechat.MODID, "screen_share_hello"));

    private int protocolVersion;

    public ScreenShareHelloPacket() {

    }

    public ScreenShareHelloPacket(int protocolVersion) {
        this.protocolVersion = protocolVersion;
    }

    public int getProtocolVersion() {
        return protocolVersion;
    }

    @Override
    public ScreenShareHelloPacket fromBytes(FriendlyByteBuf buf) {
        protocolVersion = buf.readVarInt();
        return this;
    }

    @Override
    public void toBytes(FriendlyByteBuf buf) {
        buf.writeVarInt(protocolVersion);
    }

    @Override
    public Type<ScreenShareHelloPacket> type() {
        return SCREEN_SHARE_HELLO;
    }

}
