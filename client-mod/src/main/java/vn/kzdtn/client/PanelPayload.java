package vn.kzdtn.client;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record PanelPayload(String data) implements CustomPacketPayload {
    public static final Type<PanelPayload> TYPE = new Type<>(
        Identifier.fromNamespaceAndPath("kzdtnbotpl", "panel")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, PanelPayload> CODEC =
        StreamCodec.composite(ByteBufCodecs.STRING_UTF8, PanelPayload::data, PanelPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
