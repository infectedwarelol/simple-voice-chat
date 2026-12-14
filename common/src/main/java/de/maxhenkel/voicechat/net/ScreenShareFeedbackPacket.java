package de.maxhenkel.voicechat.net;

import de.maxhenkel.voicechat.Voicechat;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.UUID;

public class ScreenShareFeedbackPacket implements Packet<ScreenShareFeedbackPacket> {

    public static final CustomPacketPayload.Type<ScreenShareFeedbackPacket> SCREEN_SHARE_FEEDBACK = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(Voicechat.MODID, "screen_share_feedback"));
    public static final int MAX_LOSS_PERMILLE = 1000;

    private UUID owner;
    private int lossPermille;
    private boolean keyframeRequested;

    public ScreenShareFeedbackPacket() {

    }

    public ScreenShareFeedbackPacket(UUID owner, int lossPermille, boolean keyframeRequested) {
        this.owner = owner;
        this.lossPermille = Math.clamp(lossPermille, 0, MAX_LOSS_PERMILLE);
        this.keyframeRequested = keyframeRequested;
    }

    public UUID getOwner() {
        return owner;
    }

    public int getLossPermille() {
        return lossPermille;
    }

    public boolean isKeyframeRequested() {
        return keyframeRequested;
    }

    @Override
    public ScreenShareFeedbackPacket fromBytes(FriendlyByteBuf buf) {
        owner = buf.readUUID();
        lossPermille = Math.clamp(buf.readVarInt(), 0, MAX_LOSS_PERMILLE);
        keyframeRequested = buf.readBoolean();
        return this;
    }

    @Override
    public void toBytes(FriendlyByteBuf buf) {
        buf.writeUUID(owner);
        buf.writeVarInt(lossPermille);
        buf.writeBoolean(keyframeRequested);
    }

    @Override
    public Type<ScreenShareFeedbackPacket> type() {
        return SCREEN_SHARE_FEEDBACK;
    }

}
