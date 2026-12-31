package dev.godorb.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class ModeScreen extends Screen {
    private final Screen parent;

    public ModeScreen(Screen parent) {
        super(Component.literal("Choose your way of life"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        add("Survival", -105, () -> GodOrbClient.send("godorb mode survival"));
        add("Creative", 5, () -> GodOrbClient.send("godorb mode creative"));
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> minecraft.setScreen(parent))
            .bounds(width / 2 - 50, height / 2 + 24, 100, 20).build());
    }

    private void add(String label, int offset, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(label), b -> {
            action.run();
            onClose();
        }).bounds(width / 2 + offset, height / 2 - 6, 100, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.drawCenteredString(font, title, width / 2, height / 2 - 30, 0xFFFFFFFF);
        super.render(g, mouseX, mouseY, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
