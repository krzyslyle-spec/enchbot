package pl.enchbot;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.io.*;
import java.nio.file.*;
import java.util.*;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class EnchBot implements ClientModInitializer {
    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("enchbot.properties");
    private final Properties cfg = new Properties();
    static EnchBot INSTANCE;
    boolean on, grind, mining;
    private int wait, tries, noOffer, mineTicks, mineSlot;
    private Item target;

    @Override
    public void onInitializeClient() {
        INSTANCE = this;
        try (Reader r = Files.newBufferedReader(file)) { cfg.load(r); } catch (IOException ignored) {}
        KeyMapping key = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "EnchBot start/stop", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, KeyMapping.Category.MISC));

        ClientCommandRegistrationCallback.EVENT.register((d, access) -> d.register(literal("enchbot")
            .then(literal("enchant").then(argument("nazwa", StringArgumentType.word())
                .then(argument("poziom", IntegerArgumentType.integer(1, 5)).executes(c -> {
                    cfg.setProperty("enchant", "minecraft:" + StringArgumentType.getString(c, "nazwa"));
                    cfg.setProperty("level", "" + IntegerArgumentType.getInteger(c, "poziom"));
                    save(); say("Ustawiono.");
                    return 1;
                }))))));

        ClientPlayConnectionEvents.DISCONNECT.register((h, mc) -> on = false);
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (key.consumeClick()) toggle(mc);
            if (!on || mc.player == null) return;
            if (mining) {
                if (!Miner.INSTANCE.on) { mining = false; on = false; say("Kopacz stanął, wyłączam pętlę"); }
                else if (++mineTicks >= 1200) { // sprawdzaj poziom co minutę (20 ticków = 1 s)
                    mineTicks = 0;
                    if (mc.player.experienceLevel >= 30) { Miner.INSTANCE.halt(mc); mining = false; tries = 0; wait = 10; }
                }
            } else if (--wait <= 0) { wait = 10; step(mc); }
        });
    }

    void toggle(Minecraft mc) {
        if (on) {
            if (mining) { Miner.INSTANCE.halt(mc); mining = false; }
            stop(mc, "Wyłączony"); return;
        }
        ItemStack held = mc.player.getMainHandItem();
        if (!cfg.containsKey("enchant")) { say("Najpierw: /enchbot enchant fortune 3"); return; }
        if (held.isEmpty() || held.isEnchanted() || held.getCount() != 1) { say("Trzymaj 1 niezaklęty przedmiot."); return; }
        target = held.getItem();
        // kilof do kopania: inny slot hotbara niż trzymany, najlepiej już zaklęty
        var inv = mc.player.getInventory();
        mineSlot = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack s = inv.getItem(i);
            if (i == inv.getSelectedSlot() || !s.is(ItemTags.PICKAXES)) continue;
            if (mineSlot < 0 || (s.isEnchanted() && !inv.getItem(mineSlot).isEnchanted())) mineSlot = i;
        }
        on = true; grind = false; mining = false; tries = 0; noOffer = 0; wait = 0;
        say("Włączony");
    }

    void set(String name, int level) {
        cfg.setProperty("enchant", name.contains(":") ? name : "minecraft:" + name);
        cfg.setProperty("level", "" + level);
        save();
    }

    String get(String k, String def) { return cfg.getProperty(k, def); }

    private void step(Minecraft mc) {
        var p = mc.player;
        AbstractContainerMenu m = p.containerMenu;
        // za mało poziomów i są dodane bloki: idź kopać
        if (!grind && !p.isCreative() && p.experienceLevel < 30 && !Miner.INSTANCE.blocks.isEmpty()) {
            if (m != p.inventoryMenu) p.closeContainer();
            else if (mc.screen == null) {
                if (Miner.INSTANCE.start(mc, mineSlot)) { mining = true; mineTicks = 0; }
                else stop(mc, "Włóż do hotbara drugi kilof (do kopania) i włącz od nowa");
            }
            return;
        }
        boolean rightMenu = grind ? m instanceof GrindstoneMenu : m instanceof EnchantmentMenu;
        if (!rightMenu) {
            if (m != p.inventoryMenu || mc.screen != null) return; // czekaj, gracz ma coś otwarte
            if (++tries > 5) { stop(mc, "Nie mogę otworzyć bloku"); return; }
            open(mc, grind ? Blocks.GRINDSTONE : Blocks.ENCHANTING_TABLE);
            return;
        }
        tries = 0;
        if (grind) {
            if (!m.getSlot(2).getItem().isEmpty()) { click(mc, 2); grind = false; p.closeContainer(); }
            else {
                int i = findItem(m, 3);
                if (i < 0 || !m.getSlot(0).getItem().isEmpty() || !m.getSlot(1).getItem().isEmpty()) stop(mc, "Problem z kamieniem szlifierskim");
                else click(mc, i);
            }
            return;
        }
        EnchantmentMenu e = (EnchantmentMenu) m;
        ItemStack in = m.getSlot(0).getItem();
        if (in.isEmpty()) {
            int i = findItem(m, 2);
            if (i < 0) stop(mc, "W ekwipunku ma być dokładnie 1 sztuka tego przedmiotu");
            else click(mc, i);
        } else if (in.isEnchanted() || in.is(Items.ENCHANTED_BOOK)) {
            boolean ok = has(in);
            click(mc, 0); // z powrotem do ekwipunku
            p.closeContainer();
            if (ok) stop(mc, "Trafiony!"); else grind = true;
        } else if (!p.isCreative() && p.experienceLevel < 30) {
            stop(mc, "Za mało poziomów (min. 30)");
        } else if (!p.isCreative() && m.getSlot(1).getItem().getCount() < 3) {
            for (int i = 2; i < m.slots.size(); i++)
                if (m.getSlot(i).getItem().is(Items.LAPIS_LAZULI)) { click(mc, i); return; }
            stop(mc, "Brak lapisu");
        } else if (e.costs[2] >= 30) {
            noOffer = 0;
            mc.gameMode.handleInventoryButtonClick(m.containerId, 2);
        } else if (++noOffer > 3) {
            stop(mc, "Brak oferty za 30 (potrzeba 15 biblioteczek)");
        }
    }

    private void open(Minecraft mc, Block block) {
        BlockPos c = mc.player.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(c.offset(-5, -3, -5), c.offset(5, 4, 5))) {
            if (mc.level.getBlockState(pos).is(block) && mc.player.isWithinBlockInteractionRange(pos, 0)) {
                BlockPos found = pos.immutable();
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(found), Direction.UP, found, false));
                return;
            }
        }
        stop(mc, "Nie widzę w zasięgu: " + block.getName().getString());
    }

    // zwraca slot tylko gdy jest dokładnie jedna sztuka, żeby nie zeszlifować innego sprzętu
    private int findItem(AbstractContainerMenu m, int from) {
        int found = -1;
        for (int i = from; i < m.slots.size(); i++) {
            if (mineSlot >= 0 && i == m.slots.size() - 9 + mineSlot) continue; // kilof do kopania zostaje
            ItemStack s = m.getSlot(i).getItem();
            if (s.is(target) || (target == Items.BOOK && s.is(Items.ENCHANTED_BOOK))) {
                if (found >= 0) return -1;
                found = i;
            }
        }
        return found;
    }

    private boolean has(ItemStack s) {
        for (var en : EnchantmentHelper.getEnchantmentsForCrafting(s).entrySet())
            if (en.getKey().getRegisteredName().equals(cfg.getProperty("enchant"))
                    && en.getIntValue() >= Integer.parseInt(cfg.getProperty("level"))) return true;
        return false;
    }

    private void click(Minecraft mc, int slot) {
        mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId, slot, 0, ClickType.QUICK_MOVE, mc.player);
    }

    private void stop(Minecraft mc, String why) {
        on = false;
        if (mc.player.containerMenu != mc.player.inventoryMenu) mc.player.closeContainer();
        say(why);
    }

    private void save() {
        try (Writer w = Files.newBufferedWriter(file)) { cfg.store(w, null); } catch (IOException ignored) {}
    }

    private static void say(String s) {
        var p = Minecraft.getInstance().player;
        if (p != null) p.displayClientMessage(Component.literal("[EnchBot] " + s), false);
    }
}
