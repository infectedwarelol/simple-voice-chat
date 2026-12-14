package de.maxhenkel.voicechat.voice.client;

import de.maxhenkel.voicechat.Voicechat;
import de.maxhenkel.voicechat.api.RawUdpPacket;
import de.maxhenkel.voicechat.voice.common.NetworkMessage;
import de.maxhenkel.voicechat.voice.common.ScreenRelayPacket;
import de.maxhenkel.voicechat.voice.common.Utils;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

import javax.annotation.Nullable;
import javax.crypto.BadPaddingException;
import javax.crypto.IllegalBlockSizeException;
import javax.crypto.NoSuchPaddingException;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;

public class ClientNetworkMessage {

    @Nullable
    public static NetworkMessage readPacketClient(RawUdpPacket packet, ClientVoicechatConnection client) throws IllegalAccessException, InstantiationException, IOException, InvalidAlgorithmParameterException, NoSuchPaddingException, IllegalBlockSizeException, NoSuchAlgorithmException, BadPaddingException, InvalidKeyException, InvocationTargetException, NoSuchMethodException {
        byte[] data = packet.getData();
        FriendlyByteBuf b = new FriendlyByteBuf(Unpooled.wrappedBuffer(data));
        byte magicByte = b.readByte();
        if (magicByte != NetworkMessage.MAGIC_BYTE && magicByte != NetworkMessage.SCREEN_MAGIC_BYTE) {
            Voicechat.LOGGER.debug("Received invalid packet from {}", client.getAddress());
            return null;
        }
        NetworkMessage message = NetworkMessage.readFromBytes(packet.getSocketAddress(), client.getData().getSecret(), b.readByteArray(Utils.MAX_VOICE_CHAT_PACKET_SIZE), Utils.getMilliseconds());
        if (message != null && (magicByte == NetworkMessage.SCREEN_MAGIC_BYTE) != (message.getPacket() instanceof ScreenRelayPacket)) {
            return null;
        }
        return message;
    }

    public static byte[] writeClient(ClientVoicechatConnection client, NetworkMessage networkMessage) throws InvalidAlgorithmParameterException, NoSuchPaddingException, IllegalBlockSizeException, NoSuchAlgorithmException, BadPaddingException, InvalidKeyException {
        return writeClient(client, networkMessage, NetworkMessage.MAGIC_BYTE);
    }

    public static byte[] writeClient(ClientVoicechatConnection client, NetworkMessage networkMessage, byte magicByte) throws InvalidAlgorithmParameterException, NoSuchPaddingException, IllegalBlockSizeException, NoSuchAlgorithmException, BadPaddingException, InvalidKeyException {
        byte[] payload = networkMessage.write(client.getData().getSecret());
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer(1 + 16 + 5 + payload.length));
        buffer.writeByte(magicByte);
        buffer.writeUUID(client.getData().getConnectionId());
        buffer.writeByteArray(payload);

        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        return bytes;
    }

}
