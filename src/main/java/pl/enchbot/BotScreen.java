package pl.enchbot;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class BotScreen extends Screen {
    private EditBox name, level;

    BotScreen() { super(Component.literal("Panel botów")); }

    @Override
    protected void init() {
        int x = width / 2 - 100, y = height / 2 - 75;
        name = addRenderableWidget(new EditBox(font, x, y, 150, 20, Component.literal("enchant")));
        name.setValue(EnchBot.INSTANCE.get("enchant", "minecraft:fortune"));
        level = addRenderableWidget(new EditBox(font, x + 160, y, 40, 20, Component.literal("poziom")));
        level.setValue(EnchBot.INSTANCE.get("level", "3"));

        button(x, y + 25, EnchBot.INSTANCE.on ? "Zaklinanie: STOP" : "Zaklinanie: START", () -> {
            int lvl;
            try { lvl = Integer.parseInt(level.getValue().trim()); } catch (NumberFormatException e) { return; }
            EnchBot.INSTANCE.set(name.getValue().trim(), lvl);
            onClose();
            EnchBot.INSTANCE.toggle(minecraft);
        });
        button(x, y + 55, "Dodaj kamień, na który patrzę (" + Miner.INSTANCE.blocks.size() + "/4)", () -> {
            Miner.INSTANCE.add(minecraft);
            onClose();
        });
        button(x, y + 80, "Wyczyść bloki", () -> { Miner.INSTANCE.blocks.clear(); onClose(); });
        button(x, y + 105, Miner.INSTANCE.on ? "Kopacz: STOP" : "Kopacz: START", () -> {
            onClose();
            Miner.INSTANCE.toggle(minecraft);
        });
    }

    private void button(int x, int y, String text, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(x, y, 200, 20).build());
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
