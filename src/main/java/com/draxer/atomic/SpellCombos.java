package com.draxer.atomic;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Combinaciones de hechizos: dos hechizos juntos dan uno de mayor nivel o con otro efecto.
 *
 * <ul>
 *   <li>{@link Kind#ACTIVE}: con el primero (sostenido) activo, lanzas el segundo.
 *   Ej.: Sobrecarga activa + Proyección = Haz sobrecargado.</li>
 *   <li>{@link Kind#CHAIN}: lanzas el primero y, antes de 3 segundos, el segundo.</li>
 * </ul>
 *
 * Cada combinación se descubre sola la primera vez que la haces con maestría {@value Mastery#COMBO_LEVEL}
 * en ambos hechizos, o al leer un Grimorio prohibido. Cuesta el poder del segundo hechizo más un extra.
 * Para agregar una nueva: sumarla a {@link Combo} y su efecto en {@link #perform}.
 */
public final class SpellCombos {
    private SpellCombos() {}

    public enum Kind { ACTIVE, CHAIN }

    public enum Combo {
        /** Sobrecarga + Proyección: el haz se paga también con vida y sale mucho más fuerte y ancho. */
        OVERLOADED_PROJECTION("overloaded_projection", Kind.ACTIVE, MagicState.Spell.OVERLOAD, MagicState.Spell.PROJECTION, 30),
        /** Despertar + Paso sombra: el doble de distancia y daño, y quedas acelerado. */
        LIGHTNING_STEP("lightning_step", Kind.ACTIVE, MagicState.Spell.AWAKENING, MagicState.Spell.SHADOW_STEP, 15),
        /** Sigilo + Paso sombra: apareces a la espalda del enemigo al que miras y golpeas con el triple. */
        SHADOW_ASSASSINATION("shadow_assassination", Kind.ACTIVE, MagicState.Spell.SHADOW_STEALTH, MagicState.Spell.SHADOW_STEP, 20),
        /** Armadura de slime + Contraataque: ventana más larga, devuelve más y estalla alrededor. */
        SLIME_COUNTER("slime_counter", Kind.ACTIVE, MagicState.Spell.SLIME_ARMOR, MagicState.Spell.COUNTER, 15),
        /** Modo Shadow + Proyección: cinco haces en abanico. */
        SHADOW_FAN("shadow_fan", Kind.ACTIVE, MagicState.Spell.SHADOW_MODE, MagicState.Spell.PROJECTION, 40),
        /** Drenaje + Lanza de sangre: más daño y te cura mucho más. */
        CRIMSON_LANCE("crimson_lance", Kind.ACTIVE, MagicState.Spell.BLOOD_DRAIN, MagicState.Spell.BLOOD_LANCE, 20),
        /** Detección de maná, y luego Paso sombra: saltas a la espalda del enemigo marcado más cercano. */
        HUNT("hunt", Kind.CHAIN, MagicState.Spell.MANA_SENSE, MagicState.Spell.SHADOW_STEP, 10);

        private final String id;
        private final Kind kind;
        private final MagicState.Spell first;
        private final MagicState.Spell second;
        private final int extra;

        Combo(String id, Kind kind, MagicState.Spell first, MagicState.Spell second, int extra) {
            this.id = id;
            this.kind = kind;
            this.first = first;
            this.second = second;
            this.extra = extra;
        }

        public String id() {
            return id;
        }

        public Kind kind() {
            return kind;
        }

        public MagicState.Spell first() {
            return first;
        }

        public MagicState.Spell second() {
            return second;
        }

        /** Poder extra (base, antes de Eficiencia) que cuesta además del segundo hechizo. */
        public int extra() {
            return extra;
        }

        public int bit() {
            return 1 << ordinal();
        }
    }

    /** Ventana para encadenar (ticks). */
    static final int CHAIN_TICKS = 60;

    private record Last(MagicState.Spell spell, long time) {}

    private static final Map<UUID, Last> LAST = new HashMap<>();
    /** Pistas ya dadas en esta sesión (jugador/combinación). */
    private static final Set<String> HINTED = new HashSet<>();

    /** Anota un hechizo lanzado (para las cadenas). */
    static void cast(ServerPlayer player, MagicState.Spell spell) {
        LAST.put(player.getUUID(), new Last(spell, player.level().getGameTime()));
    }

    static void forget(UUID player) {
        LAST.remove(player);
        HINTED.removeIf(k -> k.startsWith(player + "/"));
    }

    /** ¿Lanzar {@code spell} ahora forma una combinación? Si se puede descubrir, la descubre. */
    static Combo find(ServerPlayer player, MagicState.Spell spell) {
        MagicState s = Magic.state(player);
        for (Combo combo : Combo.values()) {
            if (combo.second() != spell || !Magic.knows(player, combo.first())) continue;
            boolean ready = switch (combo.kind()) {
                case ACTIVE -> s.on(combo.first());
                case CHAIN -> {
                    Last last = LAST.get(player.getUUID());
                    yield last != null && last.spell() == combo.first()
                            && player.level().getGameTime() - last.time() <= CHAIN_TICKS;
                }
            };
            if (!ready) continue;
            if (s.discovered(combo)) return combo;
            if (player.isCreative() || Mastery.level(player, combo.first()) >= Mastery.COMBO_LEVEL
                    && Mastery.level(player, combo.second()) >= Mastery.COMBO_LEVEL) {
                discover(player, combo);
                return combo;
            }
            // Aún no: una pista, una vez por sesión.
            if (HINTED.add(player.getUUID() + "/" + combo.id())) {
                player.sendSystemMessage(Component.translatable("message.draxatomic.combo_hint",
                        Component.translatable("spell.draxatomic." + combo.first().id()),
                        Component.translatable("spell.draxatomic." + combo.second().id()), Mastery.COMBO_LEVEL)
                        .withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.ITALIC));
            }
        }
        return null;
    }

    /** Descubre una combinación (al hacerla por primera vez o con un Grimorio prohibido). */
    static void discover(ServerPlayer player, Combo combo) {
        Magic.setState(player, Magic.state(player).withCombo(combo));
        player.sendSystemMessage(Component.translatable("message.draxatomic.combo_discovered",
                Component.translatable("combo.draxatomic." + combo.id()).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                Component.translatable("spell.draxatomic." + combo.first().id()),
                Component.translatable("spell.draxatomic." + combo.second().id())).withStyle(ChatFormatting.LIGHT_PURPLE));
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE,
                SoundSource.PLAYERS, 0.7F, 1.4F);
        Achievements.grant(player, "first_combo");
    }

    // ---------------------------------------------------------------- efectos

    static void perform(ServerLevel level, ServerPlayer player, Combo combo) {
        player.sendOverlayMessage(Component.translatable("combo.draxatomic." + combo.id()).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        switch (combo) {
            case OVERLOADED_PROJECTION -> overloadedProjection(level, player);
            case LIGHTNING_STEP -> {
                Magic.shadowStep(level, player, Magic.consumeCompression(player) * 2.0F);
                player.addEffect(new MobEffectInstance(MobEffects.SPEED, 60, 2, false, false));
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, player.getX(), player.getY() + 1, player.getZ(), 40, 0.5, 0.8, 0.5, 0.2);
                level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 0.4F, 1.8F);
            }
            case SHADOW_ASSASSINATION -> behind(level, player, aimed(level, player, 24), 3.0F);
            case SLIME_COUNTER -> Magic.openCounter(level, player, 30, true);
            case SHADOW_FAN -> shadowFan(level, player);
            case CRIMSON_LANCE -> {
                Magic.bloodLance(level, player, 1.6F, 0.6F);
                level.sendParticles(ModParticles.BLOOD_DROP.value(), player.getX(), player.getY() + 1, player.getZ(), 40, 0.6, 0.8, 0.6, 0.1);
            }
            case HUNT -> behind(level, player, marked(level, player), 2.0F);
        }
        Mastery.gain(player, combo.first(), 6, null);
        Mastery.gain(player, combo.second(), 6, null);
    }

    /** Haz sobrecargado: la vida alimenta la Proyección (×2,5) y el final siempre estalla. */
    private static void overloadedProjection(ServerLevel level, ServerPlayer player) {
        float hp = Math.min(6.0F, player.getHealth() - 2.0F);
        if (hp > 0) player.hurtServer(level, level.damageSources().magic(), hp);
        Vec3 c = player.position().add(0, 1.0, 0);
        level.sendParticles(ModParticles.LIGHT_SHARD.value(), true, false, c.x, c.y, c.z, 40, 0.5, 0.8, 0.5, 0.2);
        Fx3D.shards(level, c, 6, 2.0, 18);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.WITHER_SHOOT, SoundSource.PLAYERS, 0.8F, 0.6F);
        float mult = Magic.consumeCompression(player) * Magic.power(player, MagicState.Spell.PROJECTION) * 2.5F;
        Magic.projection(level, player, mult, false);
    }

    /** Proyección de sombra: el haz central y cuatro más en abanico (±12° y ±24°). */
    private static void shadowFan(ServerLevel level, ServerPlayer player) {
        float mult = Magic.consumeCompression(player) * Magic.power(player, MagicState.Spell.PROJECTION) * 1.3F;
        Magic.projection(level, player, mult, false);
        for (int k : new int[] {-24, -12, 12, 24}) {
            Vec3 dir = Vec3.directionFromRotation(player.getXRot(), player.getYRot() + k);
            sideBeam(level, player, dir, 12.0F * mult);
        }
    }

    private static void sideBeam(ServerLevel level, ServerPlayer player, Vec3 dir, float damage) {
        Vec3 from = player.getEyePosition().add(0, -0.2, 0);
        Vec3 to = from.add(dir.scale(36 * Magic.reach(player)));
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.MISS) to = hit.getLocation();
        Fx3D.lance(level, from.add(dir.scale(1.5)), to, "minecraft:black_stained_glass");
        Vec3 seg = to.subtract(from);
        for (int i = 0; i < 12; i++) {
            Vec3 p = from.add(seg.scale(i / 12.0));
            level.sendParticles(ModParticles.SHADOW_SMOKE.value(), p.x, p.y, p.z, 1, 0.05, 0.05, 0.05, 0);
        }
        for (Entity e : level.getEntities(player, new AABB(from, to).inflate(1.0))) {
            if (!(e instanceof LivingEntity) || SlimeSkills.isFriend(e, player)) continue;
            Vec3 c = e.getBoundingBox().getCenter();
            double t = Math.max(0, Math.min(1, c.subtract(from).dot(seg) / seg.lengthSqr()));
            if (c.distanceTo(from.add(seg.scale(t))) > 0.7 + e.getBbWidth()) continue;
            e.invulnerableTime = 0;
            e.hurtServer(level, level.damageSources().indirectMagic(player, player), damage);
        }
    }

    /** El enemigo vivo más cercano a donde miras (dentro de un cono estrecho y con línea de vista). */
    private static LivingEntity aimed(ServerLevel level, ServerPlayer player, double range) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        LivingEntity best = null;
        double bestScore = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(range * Magic.reach(player)),
                e -> e != player && e.isAlive() && e instanceof Enemy && !SlimeSkills.isFriend(e, player))) {
            Vec3 to = e.getBoundingBox().getCenter().subtract(eye);
            double dot = to.normalize().dot(look);
            if (dot < 0.9 || !player.hasLineOfSight(e)) continue;
            double score = dot / Math.max(1, to.length());
            if (score > bestScore) {
                bestScore = score;
                best = e;
            }
        }
        return best;
    }

    /** El enemigo marcado (brillando por la Detección de maná) más cercano. */
    private static LivingEntity marked(ServerLevel level, ServerPlayer player) {
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(48 * Magic.reach(player)),
                e -> e.isAlive() && e instanceof Enemy && e.hasEffect(MobEffects.GLOWING))) {
            double d = e.distanceToSqr(player);
            if (d < bestDist) {
                bestDist = d;
                best = e;
            }
        }
        return best;
    }

    /** Aparece a la espalda del objetivo y golpea; sin objetivo, es un Paso sombra normal. */
    private static void behind(ServerLevel level, ServerPlayer player, LivingEntity target, float mult) {
        if (target == null) {
            Magic.shadowStep(level, player, Magic.consumeCompression(player));
            return;
        }
        Vec3 back = target.getLookAngle().multiply(1, 0, 1);
        if (back.lengthSqr() < 1.0E-4) back = target.position().subtract(player.position()).multiply(1, 0, 1);
        back = back.normalize();
        Vec3 spot = target.position().subtract(back.scale(1.2 + target.getBbWidth() / 2));
        BlockPos at = BlockPos.containing(spot);
        if (!level.getBlockState(at).isAir() || !level.getBlockState(at.above()).isAir()) spot = target.position();
        level.sendParticles(ModParticles.SHADOW_SMOKE.value(), player.getX(), player.getY() + 1, player.getZ(), 24, 0.4, 0.8, 0.4, 0.03);
        player.teleportTo(spot.x, spot.y, spot.z);
        player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        player.fallDistance = 0;
        float comp = Magic.consumeCompression(player);
        target.invulnerableTime = 0;
        target.hurtServer(level, level.damageSources().playerAttack(player),
                6.0F * Magic.power(player, MagicState.Spell.SHADOW_STEP) * comp * mult + 4.0F);
        target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 2));
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, target.getX(), target.getY() + 1, target.getZ(), 3, 0.3, 0.3, 0.3, 0);
        level.sendParticles(ModParticles.SHADOW_SMOKE.value(), spot.x, spot.y + 1, spot.z, 24, 0.4, 0.8, 0.4, 0.03);
        level.playSound(null, spot.x, spot.y, spot.z, SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1.2F, 0.6F);
        level.playSound(null, spot.x, spot.y, spot.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.7F, 1.6F);
        Mastery.gain(player, MagicState.Spell.SHADOW_STEP, 5, target);
    }

    /** Contraataque de slime: al devolver el golpe, una onda de slime empuja y daña alrededor. */
    static void slimeBurst(ServerLevel level, ServerPlayer player, float damage) {
        Vec3 c = player.position();
        Fx3D.ring(level, c.add(0, 0.4, 0), 4.0, 14, 14);
        level.sendParticles(ParticleTypes.ITEM_SLIME, c.x, c.y + 0.6, c.z, 50, 2.0, 0.4, 2.0, 0.1);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.SLIME_BLOCK_BREAK, SoundSource.PLAYERS, 1.5F, 0.6F);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(4.5),
                e -> e != player && e instanceof Enemy && !SlimeSkills.isFriend(e, player))) {
            e.hurtServer(level, level.damageSources().playerAttack(player), Math.max(4.0F, damage * 1.5F));
            Vec3 push = e.position().subtract(c).normalize().scale(1.3);
            e.push(push.x, 0.45, push.z);
            e.hurtMarked = true;
            e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 1));
        }
    }
}
