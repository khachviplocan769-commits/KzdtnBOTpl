package vn.panel;

import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

import java.net.InetSocketAddress;
import java.util.UUID;

/** Người chơi giả: server coi như người thật, còn phím bấm do plugin quyết định. */
final class FakeBot extends ServerPlayer {

    private static final class Silent extends net.minecraft.network.Connection {
        Silent() {
            super(PacketFlow.SERVERBOUND);
            this.channel = new EmbeddedChannel();
            this.address = new InetSocketAddress("127.0.0.1", 0);
        }
        @Override public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> info, T listener) {}
        @Override public void send(Packet<?> packet, ChannelFutureListener listener, boolean flush) {}
    }

    private FakeBot(MinecraftServer server, ServerLevel level, GameProfile profile) {
        super(server, level, profile, ClientInformation.createDefault());
    }

    // không có máy khách, nên server tự tính di chuyển
    @Override public boolean isClientAuthoritative() { return false; }

    static FakeBot spawn(String name, Location at, Player skin) {
        MinecraftServer server = ((CraftServer) org.bukkit.Bukkit.getServer()).getServer();
        ServerLevel level = ((CraftWorld) at.getWorld()).getHandle();
        GameProfile profile = skin == null ? new GameProfile(UUID.randomUUID(), name)
                : new GameProfile(UUID.randomUUID(), name, ((CraftPlayer) skin).getHandle().getGameProfile().properties());
        FakeBot bot = new FakeBot(server, level, profile);
        server.getPlayerList().placeNewPlayer(new Silent(), bot, CommonListenerCookie.createInitial(profile, false));
        bot.getBukkitEntity().teleport(at);
        return bot;
    }

    Player player() { return getBukkitEntity(); }

    void input(float forward, float side, boolean jump, boolean sprint) {
        this.zza = forward;
        this.xxa = side;
        setJumping(jump);
        setSprinting(sprint);
    }

    void look(float yaw, float pitch) {
        setYRot(yaw);
        setXRot(pitch);
        setYHeadRot(yaw);
    }

    boolean bumped() { return horizontalCollision; }

    void remove() {
        ((CraftServer) org.bukkit.Bukkit.getServer()).getServer().getPlayerList().remove(this);
    }
}
