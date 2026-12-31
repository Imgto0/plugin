package dev.godorb.client;

import dev.godorb.GodOrb;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionResult;

public class GodOrbClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide() && GodOrb.isBook(player.getItemInHand(hand))) {
                Minecraft.getInstance().setScreen(new BookScreen());
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
    }

    static void send(String command) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.connection.sendCommand(command);
    }
}
