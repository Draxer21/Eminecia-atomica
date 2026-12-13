package com.draxer.atomic;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Receta del Telar que convierte toda la reserva en una canalización dirigible. */
final class ManaTorrent {
    private record Active(ServerLevel level, long start, int duration, float reserve) {}

    private static final Map<UUID, Active> ACTIVE = new HashMap<>();

    private ManaTorrent() {}

    static boolean matches(List<MagicState.Spell> spells, List<Element> elements) {
        return elements.isEmpty() && spells.size() == 2
                && spells.contains(MagicState.Spell.PROJECTION) && spells.contains(MagicState.Spell.OVERLOAD);
    }

    static int minimum(int maxMana) {
        return Math.min(maxMana, Math.max(30, maxMana / 3));
    }

    static boolean active(ServerPlayer player) {
        return ACTIVE.containsKey(player.getUUID());
    }

    static boolean start(ServerLevel level, ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || active(player)) return false;
        int maxMana = Mana.max(player);
        int minimum = minimum(maxMana);
        int stored = Mana.consumeReserve(player, minimum);
        if (stored == 0) {
            player.sendOverlayMessage(Component.translatable("message.draxatomic.torrent_need", minimum).withStyle(ChatFormatting.RED));
            return false;
        }

        float fraction = stored / (float) maxMana;
        int duration = 24 + Math.round(36 * fraction);
        Magic.selectWithStoppedChannel(player, Magic.state(player));
        ACTIVE.put(player.getUUID(), new Active(level, level.getGameTime(), duration, fraction));
        player.sendOverlayMessage(Component.translatable("message.draxatomic.torrent_cast", stored).withStyle(ChatFormatting.LIGHT_PURPLE));
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_SONIC_BOOM,
                SoundSource.PLAYERS, 1.0F, 0.75F);
        return true;
    }

    static void tick(ServerLevel level, ServerPlayer player) {
        Active channel = ACTIVE.get(player.getUUID());
        if (channel == null) return;
        long elapsed = level.getGameTime() - channel.start();
        if (level != channel.level() || elapsed >= channel.duration() || !player.isAlive() || player.isSpectator()) {
            stop(player);
            return;
        }

        Vec3 from = player.getEyePosition().add(0, -0.2, 0);
        Vec3 look = player.getLookAngle();
        var impact = Magic.projectionImpact(level, player, from, look);
        Vec3 to = impact.getLocation();
        Magic.updateProjectionVisual(level, player, from, to, 0.50F + 0.42F * channel.reserve(), true,
                impact.getType() != HitResult.Type.MISS);
        if (elapsed % 5 != 0) return;

        Vec3 beam = to.subtract(from);
        double length = beam.length();
        if (length < 0.001) return;
        Vec3 axis = beam.scale(1.0 / length);
        double width = 1.05 + 0.85 * channel.reserve();
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, new AABB(from, to).inflate(width),
                entity -> entity != player && entity.isAlive() && !SlimeSkills.isFriend(entity, player))) {
            Vec3 center = target.getBoundingBox().getCenter();
            double along = center.subtract(from).dot(axis);
            if (along < 0 || along > length || center.distanceToSqr(from.add(axis.scale(along))) > width * width) continue;
            if (level.clip(new ClipContext(from, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
                    .getType() != HitResult.Type.MISS) continue;
            target.invulnerableTime = 0;
            target.hurtServer(level, level.damageSources().indirectMagic(player, player), 6.0F + 4.0F * channel.reserve());
            target.push(axis.x * 0.30, 0.06, axis.z * 0.30);
            target.hurtMarked = true;
        }
    }

    static void stop(ServerPlayer player) {
        if (ACTIVE.remove(player.getUUID()) != null) Magic.stopProjectionVisual(player.getUUID());
    }

    static void clear() {
        ACTIVE.clear();
    }
}
