package dev.godorb.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;

public class BookScreen extends Screen {
    private static final String[] COLORS = {"white", "gold", "aqua", "light_purple", "red", "green", "yellow", "dark_gray"};
    private EditBox item, amount, name, enchants, coords;
    private Button suggestion;
    private String suggested = "minecraft:diamond_sword";
    private int color;
    private boolean bold, glint;

    public BookScreen() {
        super(Component.literal("The Book Of Knownledge"));
    }

    @Override
    protected void init() {
        int x = width / 2 - 150, y = height / 2 - 100;
        item = box(x, y + 14, 140, "Item (e.g. netherite_sword)");
        suggestion = button("Pick: diamond_sword", x + 145, y + 14, 155, () -> item.setValue(suggested));
        item.setResponder(text -> {
            suggested = "";
            for (var id : BuiltInRegistries.ITEM.keySet()) {
                String s = id.toString();
                if (s.contains(text.toLowerCase()) && (suggested.isEmpty() || s.length() < suggested.length())) suggested = s;
            }
            suggestion.setMessage(Component.literal(suggested.isEmpty() ? "No match" : "Pick: " + suggested.replace("minecraft:", "")));
        });
        amount = box(x, y + 38, 50, "Amount");
        amount.setValue("1");
        name = box(x + 55, y + 38, 245, "Custom name (optional)");
        enchants = box(x, y + 62, 300, "Enchants: sharpness:5,unbreaking:3,mending");
        button("Color: " + COLORS[color], x, y + 86, 120, b -> {
            color = (color + 1) % COLORS.length;
            b.setMessage(Component.literal("Color: " + COLORS[color]));
        });
        button("Bold: off", x + 125, y + 86, 85, b -> {
            bold = !bold;
            b.setMessage(Component.literal("Bold: " + (bold ? "on" : "off")));
        });
        button("Glint: off", x + 215, y + 86, 85, b -> {
            glint = !glint;
            b.setMessage(Component.literal("Glint: " + (glint ? "on" : "off")));
        });
        button("Give me the item", x, y + 110, 300, () -> {
            String id = item.getValue().trim().toLowerCase().replace(' ', '_');
            if (id.isEmpty()) return;
            String count = amount.getValue().matches("[0-9]{1,4}") ? amount.getValue() : "1";
            GodOrbClient.send("godorb give " + id + ";" + count + ";" + COLORS[color] + ";" + bold + ";" + glint
                + ";" + enchants.getValue().replace(";", "") + ";" + name.getValue());
        });
        coords = box(x, y + 140, 180, "Ride to: x y z");
        button("Ride the god", x + 185, y + 140, 115, () -> {
            String[] c = coords.getValue().trim().split("[ ,]+");
            if (c.length != 3) return;
            GodOrbClient.send("godorb ride " + c[0] + " " + c[1] + " " + c[2]);
            onClose();
        });
        button("Game mode...", x, y + 168, 98, () -> minecraft.setScreen(new ModeScreen(this)));
        button("Follow on/off", x + 101, y + 168, 98, () -> GodOrbClient.send("godorb follow"));
        button("Help me", x + 202, y + 168, 98, () -> GodOrbClient.send("godorb help"));
    }

    private EditBox box(int x, int y, int w, String hint) {
        EditBox box = new EditBox(font, x, y, w, 20, Component.literal(hint));
        box.setMaxLength(128);
        box.setHint(Component.literal(hint));
        return addRenderableWidget(box);
    }

    private Button button(String label, int x, int y, int w, Runnable action) {
        return button(label, x, y, w, b -> action.run());
    }

    private Button button(String label, int x, int y, int w, Button.OnPress action) {
        return addRenderableWidget(Button.builder(Component.literal(label), action).bounds(x, y, w, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int x = width / 2 - 158, y = height / 2 - 108;
        g.fill(x, y, x + 316, y + 202, 0xE0050508);
        g.fill(x, y, x + 316, y + 1, 0xFFFFFFFF);
        g.fill(x, y + 201, x + 316, y + 202, 0xFF555555);
        g.drawCenteredString(font, title, width / 2, y + 7, 0xFFFFFFFF);
        super.render(g, mouseX, mouseY, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
