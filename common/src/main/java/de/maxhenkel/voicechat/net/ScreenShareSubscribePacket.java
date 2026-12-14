package de.maxhenkel.voicechat.net;

import de.maxhenkel.voicechat.Voicechat;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import javax.annotation.Nullable;
import java.util.UUID;

public class ScreenShareSubscribePacket implements Packet<ScreenShareSubscribePacket> {

    public static final CustomPacketPayload.Type<ScreenShareSubscribePacket> SCREEN_SHARE_SUBSCRIBE = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(Voicechat.MODID, "screen_share_subscribe"));

    @Nullable
    private UUID owner;

    public ScreenShareSubscribePacket() {

    }

    public ScreenShareSubscribePacket(@Nullable UUID owner) {
        this.owner = owner;
    }

    @Nullable
    public UUID getOwner() {
        return owner;
    }

    @Override
    public ScreenShareSubscribePacket fromBytes(FriendlyByteBuf buf) {
        owner = buf.readBoolean() ? buf.readUUID() : null;
        return this;
    }

    @Override
    public void toBytes(FriendlyByteBuf buf) {
        buf.writeBoolean(owner != null);
        if (owner != null) {
            buf.writeUUID(owner);
        }
    }

    @Override
    public Type<ScreenShareSubscribePacket> type() {
        return SCREEN_SHARE_SUBSCRIBE;
    }

}
