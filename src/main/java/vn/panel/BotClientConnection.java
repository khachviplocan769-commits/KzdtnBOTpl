package vn.panel;

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;

import java.lang.reflect.Field;

/**
 * Connection nội bộ cho fake player không có client/socket thật.
 *
 * Cách làm tương tự VexBot: dùng EmbeddedChannel thay vì mở socket localhost.
 * Các packet gửi ra ngoài được bỏ qua vì bot được điều khiển trực tiếp bởi plugin.
 */
final class BotClientConnection extends Connection {

    private static final Field CHANNEL_FIELD = findChannelField();

    private final EmbeddedChannel embeddedChannel;

    BotClientConnection() {
        super(PacketFlow.SERVERBOUND);
        this.embeddedChannel = new EmbeddedChannel();
        try {
            CHANNEL_FIELD.set(this, embeddedChannel);
        } catch (IllegalAccessException exception) {
            embeddedChannel.finishAndReleaseAll();
            throw new IllegalStateException("Không thể gắn EmbeddedChannel vào fake-player connection", exception);
        }
    }

    private static Field findChannelField() {
        try {
            Field field = Connection.class.getDeclaredField("channel");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    @Override
    public void send(Packet<?> packet, ChannelFutureListener listener, boolean flush) {
        // Fake player không có client nhận packet.
    }

    @Override
    public void setReadOnly() {
        // Không có socket thật để chuyển sang read-only.
    }

    @Override
    public void handleDisconnection() {
        // Không có client/socket cần xử lý ngắt kết nối.
    }

    @Override
    public void setListenerForServerboundHandshake(PacketListener listener) {
        // PlayerList tự gắn listener trong placeNewPlayer.
    }

    @Override
    public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> protocolInfo, T listener) {
        // Không nhận packet từ client; input được mô phỏng trực tiếp trong FakeBot.
    }

    void closeEmbeddedChannel() {
        embeddedChannel.finishAndReleaseAll();
    }
}
