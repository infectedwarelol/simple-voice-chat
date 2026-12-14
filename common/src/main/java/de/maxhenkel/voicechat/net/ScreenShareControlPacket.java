package de.maxhenkel.voicechat.net;

import de.maxhenkel.voicechat.Voicechat;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public class ScreenShareControlPacket implements Packet<ScreenShareControlPacket> {

    public static final CustomPacketPayload.Type<ScreenShareControlPacket> SCREEN_SHARE_CONTROL = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(Voicechat.MODID, "screen_share_control"));

    private Action action;
    private int width;
    private int height;
    private int fps;

    public ScreenShareControlPacket() {

    }

    public ScreenShareControlPacket(Action action, int width, int height, int fps) {
        this.action = action;
        this.width = width;
        this.height = height;
        this.fps = fps;
    }

    public Action getAction() {
        return action;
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

    @Override
    public ScreenShareControlPacket fromBytes(FriendlyByteBuf buf) {
        action = buf.readEnum(Action.class);
        width = buf.readVarInt();
        height = buf.readVarInt();
        fps = buf.readVarInt();
        return this;
    }

    @Override
    public void toBytes(FriendlyByteBuf buf) {
        buf.writeEnum(action);
        buf.writeVarInt(width);
        buf.writeVarInt(height);
        buf.writeVarInt(fps);
    }

    @Override
    public Type<ScreenShareControlPacket> type() {
        return SCREEN_SHARE_CONTROL;
    }

    public enum Action {
        START, STOP, PAUSE, RESUME, UPDATE
    }

}
