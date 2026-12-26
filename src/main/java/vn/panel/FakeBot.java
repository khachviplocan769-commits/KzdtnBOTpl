package vn.panel;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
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

import java.util.UUID;

/** Người chơi giả: server coi như người thật, còn phím bấm do plugin quyết định. */
final class FakeBot extends ServerPlayer {

    private BotClientConnection botConnection;

    private FakeBot(MinecraftServer server, ServerLevel level, GameProfile profile) {
        super(server, level, profile, information());
    }

    // 127 = hiện đủ lớp ngoài của skin (mũ, áo khoác, tay áo, ống quần, áo choàng)
    private static ClientInformation information() {
        ClientInformation d = ClientInformation.createDefault();
        return new ClientInformation(d.language(), d.viewDistance(), d.chatVisibility(), d.chatColors(), 127,
            d.mainHand(), d.textFilteringEnabled(), d.allowsListing(), d.particleStatus());
    }

    // không có máy khách, nên server tự tính di chuyển
    @Override public boolean isClientAuthoritative() { return false; }

    static boolean is(Player player) {
        return player instanceof CraftPlayer craft && craft.getHandle() instanceof FakeBot;
    }

    static FakeBot spawn(String name, Location at, Player skin, Property textures) {
        MinecraftServer server = ((CraftServer) org.bukkit.Bukkit.getServer()).getServer();
        ServerLevel level = ((CraftWorld) at.getWorld()).getHandle();
        GameProfile profile = textures != null
                ? new GameProfile(UUID.randomUUID(), name, new PropertyMap(ImmutableMultimap.of("textures", textures)))
                : skin == null ? new GameProfile(UUID.randomUUID(), name)
                : new GameProfile(UUID.randomUUID(), name, ((CraftPlayer) skin).getHandle().getGameProfile().properties());
        FakeBot bot = new FakeBot(server, level, profile);
        BotClientConnection connection = new BotClientConnection();
        bot.botConnection = connection;
        server.getPlayerList().placeNewPlayer(connection, bot, CommonListenerCookie.createInitial(profile, false));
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
        if (botConnection != null) {
            botConnection.closeEmbeddedChannel();
            botConnection = null;
        }
    }
}
