package com.draxer.atomic;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

@EventBusSubscriber(modid = DraxAtomic.MOD_ID, value = Dist.CLIENT)
public final class DemoClient {
    private static int ticks;

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("draxatomic.demo")) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        switch (++ticks) {
            case 30 -> {
                mc.player.connection.sendCommand("gamemode survival");
                mc.player.connection.sendCommand("fill ~-2 299 ~-2 ~2 299 ~2 minecraft:amethyst_block");
                mc.player.connection.sendCommand("tp @s ~ 300 ~");
                mc.player.connection.sendCommand("tag @s add drax_verify_magic");
            }
            case 46 -> ClientPacketDistributor.sendToServer(new MagicPayloads.Action(
                    MagicPayloads.SELECT_MEDITATION_FOCUS, MagicState.Spell.PROJECTION.ordinal()));
            case 60 -> {
                int focus = MagicPayloads.Knowledge.latest.meditationFocus();
                LogUtils.getLogger().info("draxatomic VERIFY client_focus={}", focus == MagicState.Spell.PROJECTION.ordinal());
                mc.gui.setScreen(new MeditationScreen(new SkillScreen()));
                LogUtils.getLogger().info("DRAXDEMO meditation");
            }
            case 240 -> LogUtils.getLogger().info("DRAXDEMO end");
            default -> {}
        }
    }
}
