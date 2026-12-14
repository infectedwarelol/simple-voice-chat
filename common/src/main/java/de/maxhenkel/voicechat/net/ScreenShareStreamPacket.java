package de.maxhenkel.voicechat.net;

import de.maxhenkel.voicechat.Voicechat;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.UUID;

public class ScreenShareStreamPacket implements Packet<ScreenShareStreamPacket> {

    public static final CustomPacketPayload.Type<ScreenShareStreamPacket> SCREEN_SHARE_STREAM = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(Voicechat.MODID, "screen_share_stream"));

    private UUID owner;
    private Status status;
    private int width;
    private int height;
    private int fps;
    private EndReason reason;

    public ScreenShareStreamPacket() {

    }

    public ScreenShareStreamPacket(UUID owner, Status status, int width, int height, int fps, EndReason reason) {
        this.owner = owner;
        this.status = status;
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.reason = reason;
    }

    public static ScreenShareStreamPacket ended(UUID owner, EndReason reason) {
        return new ScreenShareStreamPacket(owner, Status.ENDED, 0, 0, 0, reason);
    }

    public UUID getOwner() {
        return owner;
    }

    public Status getStatus() {
        return status;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public int getFps() {
        return fps;
    }

    public EndReason getReason() {
        return reason;
    }

    @Override
    public ScreenShareStreamPacket fromBytes(FriendlyByteBuf buf) {
        owner = buf.readUUID();
        status = buf.readEnum(Status.class);
        width = buf.readVarInt();
        height = buf.readVarInt();
        fps = buf.readVarInt();
        reason = buf.readEnum(EndReason.class);
        return this;
    }

    @Override
    public void toBytes(FriendlyByteBuf buf) {
        buf.writeUUID(owner);
        buf.writeEnum(status);
        buf.writeVarInt(width);
        buf.writeVarInt(height);
        buf.writeVarInt(fps);
        buf.writeEnum(reason);
    }

    @Override
    public Type<ScreenShareStreamPacket> type() {
        return SCREEN_SHARE_STREAM;
    }

    public enum Status {
        ACTIVE, PAUSED, ENDED
    }

    public enum EndReason {
        NONE, STOPPED, LEFT_GROUP, DISCONNECTED, NO_PERMISSION, DISABLED, GROUP_LIMIT, NOT_IN_GROUP, NOT_CONNECTED
    }

}
