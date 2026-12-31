package pl.enchbot;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.*;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class Miner implements ClientModInitializer {
    static Miner INSTANCE;
    final List<BlockPos> blocks = new ArrayList<>();
    boolean on;
    private int stuck;
    private float health;

    @Override
    public void onInitializeClient() {
        INSTANCE = this;
        KeyMapping menu = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "Panel botów", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F8, KeyMapping.Category.MISC));
        KeyMapping key = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "Kopacz start/stop", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, KeyMapping.Category.MISC));
        ClientCommandRegistrationCallback.EVENT.register((d, a) -> d.register(literal("kopacz")
            .then(literal("dodaj").executes(c -> { add(Minecraft.getInstance()); return 1; }))
            .then(literal("czysc").executes(c -> { blocks.clear(); say("Wyczyszczono"); return 1; }))));
        ClientPlayConnectionEvents.DISCONNECT.register((h, mc) -> { if (on) release(mc); on = false; blocks.clear(); });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (key.consumeClick()) toggle(mc);
            while (menu.consumeClick()) if (mc.screen == null) mc.setScreen(new BotScreen());
            if (on && mc.player != null) step(mc);
        });
    }

    private void step(Minecraft mc) {
        var p = mc.player;
        release(mc);
        if (mc.screen != null) return;
        if (p.getHealth() < health) { stop(mc, "Dostałeś obrażenia, stop"); return; }
        health = p.getHealth();
        var tool = p.getMainHandItem();
        if (!tool.is(ItemTags.PICKAXES)) { stop(mc, "Weź kilof do ręki"); return; }
        if (tool.isDamageableItem() && tool.getMaxDamage() - tool.getDamageValue() < 10) { stop(mc, "Kilof zaraz pęknie"); return; }

        Vec3 eye = p.getEyePosition();
        BlockPos t = blocks.stream().filter(b -> mineable(mc.level.getBlockState(b)))
                .min(Comparator.comparingDouble(b -> eye.distanceToSqr(Vec3.atCenterOf(b)))).orElse(null);
        if (t == null) return; // czekamy na generator

        Vec3 d = Vec3.atCenterOf(t).subtract(eye);
        double flat = Math.sqrt(d.x * d.x + d.z * d.z);
        p.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
        p.setXRot((float) -Math.toDegrees(Math.atan2(d.y, flat)));

        if (mc.hitResult instanceof BlockHitResult h && h.getBlockPos().equals(t)) {
            stuck = 0;
            mc.options.keyAttack.setDown(true);
            return;
        }
        if (++stuck > 100) { stop(mc, "Nie mogę dojść do bloku"); return; }
        if (flat > 1.5) {
            BlockPos next = BlockPos.containing(p.getX() - d.x / flat * -0.7, p.getY(), p.getZ() + d.z / flat * 0.7);
            boolean floor = !mc.level.getBlockState(next.below()).getCollisionShape(mc.level, next.below()).isEmpty();
            if (!floor || !mc.level.getFluidState(next).isEmpty()) { stop(mc, "Przede mną dziura, woda albo lawa"); return; }
            mc.options.keyUp.setDown(true);
            if (p.horizontalCollision) mc.options.keyJump.setDown(true);
        }
    }

    private static boolean mineable(BlockState s) {
        return s.is(Blocks.STONE) || s.is(Blocks.COBBLESTONE) || s.is(Blocks.DEEPSLATE)
                || s.is(Blocks.COBBLED_DEEPSLATE) || s.is(Blocks.BASALT);
    }

    void add(Minecraft mc) {
        if (mc.hitResult instanceof BlockHitResult h && blocks.size() < 4
                && mineable(mc.level.getBlockState(h.getBlockPos())) && !blocks.contains(h.getBlockPos())) {
            blocks.add(h.getBlockPos().immutable());
            say("Blok " + blocks.size() + "/4 dodany");
        } else say("Patrz na nowy kamień (max 4)");
    }

    boolean start(Minecraft mc, Item skip) {
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            var s = inv.getItem(i);
            if (s.is(ItemTags.PICKAXES) && !s.is(skip)) {
                inv.setSelectedSlot(i);
                on = true; stuck = 0; health = mc.player.getHealth();
                return true;
            }
        }
        return false;
    }

    void halt(Minecraft mc) {
        on = false;
        release(mc);
    }

    void toggle(Minecraft mc) {
        if (on) stop(mc, "Wyłączony");
        else if (blocks.isEmpty()) say("Najpierw dodaj blok");
        else { on = true; stuck = 0; health = mc.player.getHealth(); say("Włączony"); }
    }

    private static void release(Minecraft mc) {
        mc.options.keyAttack.setDown(false);
        mc.options.keyUp.setDown(false);
        mc.options.keyJump.setDown(false);
    }

    private void stop(Minecraft mc, String why) {
        on = false;
        release(mc);
        say(why);
    }

    private static void say(String s) {
        var p = Minecraft.getInstance().player;
        if (p != null) p.displayClientMessage(Component.literal("[Kopacz] " + s), false);
    }
}
