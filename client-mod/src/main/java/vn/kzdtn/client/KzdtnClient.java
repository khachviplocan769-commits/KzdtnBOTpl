package vn.kzdtn.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

public final class KzdtnClient implements ClientModInitializer {
    private static final KeyMapping.Category CATEGORY = new KeyMapping.Category(
        Identifier.fromNamespaceAndPath("kzdtnbotpl", "main")
    );
    private static KeyMapping openPanelKey;

    @Override
    public void onInitializeClient() {
        PayloadTypeRegistry.playS2C().register(PanelPayload.TYPE, PanelPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(PanelPayload.TYPE, PanelPayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(PanelPayload.TYPE, (payload, context) ->
            KzdtnPanelScreen.acceptServerState(payload.data())
        );

        openPanelKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
            "key.kzdtnbotpl.open_panel",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F8,
            CATEGORY
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openPanelKey.consumeClick()) {
                if (client.player != null) {
                    client.setScreen(new KzdtnPanelScreen());
                    send("sync");
                }
            }
        });
    }

    public static void send(String action) {
        if (ClientPlayNetworking.getSendable().contains(PanelPayload.TYPE.id())) {
            ClientPlayNetworking.send(new PanelPayload(action));
        }
    }
}
