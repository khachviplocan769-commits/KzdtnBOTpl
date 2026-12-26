package vn.panel;

import com.google.common.collect.ImmutableMultimap;
import com.google.common.collect.Multimap;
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

    private static Property texturesOf(Player skin) {
        if (skin != null) for (var property : skin.getPlayerProfile().getProperties())
            if (property.getName().equals("textures"))
                return new Property("textures", property.getValue(), property.getSignature());
        return null;
    }

    /** authlib đổi từ 1.21.9 (GameProfile thành record), nên dựng bằng reflection để một jar chạy được cả hai. */
    @SuppressWarnings("unchecked")
    private static GameProfile profile(String name, Property textures) {
        UUID id = UUID.randomUUID();
        if (textures == null) return new GameProfile(id, name);
        try {
            try {
                PropertyMap properties = PropertyMap.class.getConstructor(Multimap.class)
                    .newInstance(ImmutableMultimap.of("textures", textures));
                return GameProfile.class.getConstructor(UUID.class, String.class, PropertyMap.class)
                    .newInstance(id, name, properties);
            } catch (NoSuchMethodException older) {
                GameProfile profile = new GameProfile(id, name);
                ((Multimap<String, Property>) GameProfile.class.getMethod("getProperties").invoke(profile))
                    .put("textures", textures);
                return profile;
            }
        } catch (ReflectiveOperationException ex) {
            return new GameProfile(id, name);
        }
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
        GameProfile profile = profile(name, textures != null ? textures : texturesOf(skin));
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
