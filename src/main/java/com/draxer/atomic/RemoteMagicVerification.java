package com.draxer.atomic;

import com.mojang.logging.LogUtils;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid = DraxAtomic.MOD_ID)
final class RemoteMagicVerification {
    private record ZoneTest(ServerPlayer owner, ServerLevel level, Mob target, long start, boolean applied) {}

    private static ZoneTest zone;

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!Boolean.getBoolean("draxatomic.selfTest") || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.removeTag("drax_verify_magic")) {
            MagicState state = MagicState.EMPTY.learn(MagicState.Spell.PROJECTION).learn(MagicState.Spell.CONCEAL);
            Magic.setState(player, state);
            int projection = SpellWeaver.baseCost(MagicState.Spell.PROJECTION);
            int conceal = SpellWeaver.baseCost(MagicState.Spell.CONCEAL);
            int expected = Math.round((projection + conceal) * 0.9F * SpellWeaver.costMultiplier(2));
            int actual = SpellWeaver.cost(player, List.of(MagicState.Spell.PROJECTION, MagicState.Spell.CONCEAL), List.of());
            LogUtils.getLogger().info("draxatomic VERIFY weave_cost={} expected={} actual={}", expected == actual, expected, actual);
            return;
        }
        if (zone == null) {
            if (Progression.meditationFocus(player) != MagicState.Spell.PROJECTION.ordinal()) return;
            Progression.selectMeditationFocus(player, MagicState.Spell.COUNTER.ordinal());
            boolean rejected = Progression.meditationFocus(player) == MagicState.Spell.PROJECTION.ordinal();
            player.setOnGround(true);
            player.setShiftKeyDown(true);
            player.setDeltaMovement(Vec3.ZERO);
            Progression.resetMeditation(player);
            for (int i = 0; i < 60; i++) Progression.onPlayerTick(event);
            player.setShiftKeyDown(false);
            MagicState trained = Magic.state(player);
            int xp = trained.masteryXp(MagicState.Spell.PROJECTION);
            LogUtils.getLogger().info("draxatomic VERIFY meditation={} xp={}", rejected && xp > 0
                    && trained.masteryXp(MagicState.Spell.CONCEAL) == 0, xp);
            Mastery.add(player, MagicState.Spell.PROJECTION, Mastery.xpFor(Mastery.MAX_LEVEL) - xp);
            ProjectionControl.select(player, ProjectionControl.RESERVE.ordinal());
            LogUtils.getLogger().info("draxatomic VERIFY technique={}", ProjectionControl.get(player) == ProjectionControl.RESERVE);

            if (!(player.level() instanceof ServerLevel level)) return;
            Mob target = EntityType.PIG.create(level, EntitySpawnReason.COMMAND);
            if (target == null) return;
            Vec3 at = player.position().add(1, 0, 0);
            target.snapTo(at.x, at.y, at.z, 0, 0);
            target.setNoAi(true);
            level.addFreshEntity(target);
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withLevel(level),
                    "forceload add " + target.getBlockX() + " " + target.getBlockZ());
            SpellWeaver.slowField(level, player, at, 4, 200);
            zone = new ZoneTest(player, level, target, level.getGameTime(), false);
            return;
        }
        if (zone.owner() != player) return;
        long elapsed = zone.level().getGameTime() - zone.start();
        if (elapsed == 23 && !zone.applied()) {
            boolean applied = zone.target().hasEffect(MobEffects.SLOWNESS);
            zone.target().removeEffect(MobEffects.SLOWNESS);
            zone = new ZoneTest(player, zone.level(), zone.target(), zone.start(), applied);
            var server = zone.level().getServer();
            player.addTag("drax_verify_portal");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                    "execute in minecraft:the_nether run teleport @a[tag=drax_verify_portal,limit=1] 0 121 0");
            player.removeTag("drax_verify_portal");
        }
        if (elapsed == 52) {
            LogUtils.getLogger().info("draxatomic VERIFY dimension_cancellation={}", zone.applied()
                    && player.level() != zone.level() && !zone.target().isRemoved() && !zone.target().hasEffect(MobEffects.SLOWNESS));
            var server = zone.level().getServer();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(zone.level()),
                    "forceload remove " + zone.target().getBlockX() + " " + zone.target().getBlockZ());
            zone.target().discard();
            zone = new ZoneTest(null, zone.level(), zone.target(), zone.start(), zone.applied());
        }
    }
}
