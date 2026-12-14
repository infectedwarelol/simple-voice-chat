package de.maxhenkel.voicechat.net;

import de.maxhenkel.voicechat.Voicechat;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public class ScreenShareConfigPacket implements Packet<ScreenShareConfigPacket> {

    public static final CustomPacketPayload.Type<ScreenShareConfigPacket> SCREEN_SHARE_CONFIG = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(Voicechat.MODID, "screen_share_config"));

    private boolean enabled;
    private boolean permitted;
    private int maxWidth;
    private int maxHeight;
    private int maxFps;
    private int maxBitrateKbps;

    public ScreenShareConfigPacket() {

    }

    public ScreenShareConfigPacket(boolean enabled, boolean permitted, int maxWidth, int maxHeight, int maxFps, int maxBitrateKbps) {
        this.enabled = enabled;
        this.permitted = permitted;
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
        this.maxFps = maxFps;
        this.maxBitrateKbps = maxBitrateKbps;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isPermitted() {
        return permitted;
    }

    public int getMaxWidth() {
        return maxWidth;
    }

    public int getMaxHeight() {
        return maxHeight;
    }

    public int getMaxFps() {
        return maxFps;
    }

    public int getMaxBitrateKbps() {
        return maxBitrateKbps;
    }

    @Override
    public ScreenShareConfigPacket fromBytes(FriendlyByteBuf buf) {
        enabled = buf.readBoolean();
        permitted = buf.readBoolean();
        maxWidth = buf.readVarInt();
        maxHeight = buf.readVarInt();
        maxFps = buf.readVarInt();
        maxBitrateKbps = buf.readVarInt();
        return this;
    }

    @Override
    public void toBytes(FriendlyByteBuf buf) {
        buf.writeBoolean(enabled);
        buf.writeBoolean(permitted);
        buf.writeVarInt(maxWidth);
        buf.writeVarInt(maxHeight);
        buf.writeVarInt(maxFps);
        buf.writeVarInt(maxBitrateKbps);
    }

    @Override
    public Type<ScreenShareConfigPacket> type() {
        return SCREEN_SHARE_CONFIG;
    }

}
