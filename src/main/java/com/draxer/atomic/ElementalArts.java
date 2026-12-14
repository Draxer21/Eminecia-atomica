package com.draxer.atomic;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Usos directos de los elementos, sin pasar por el Telar:
 * <ul>
 *   <li><b>Artes elementales</b> (X): cada elemento que conoces tiene su propio ataque; Shift + X cambia de elemento.</li>
 *   <li><b>Imbuir el arma</b> (C): tus golpes llevan el elemento elegido un rato (efecto, debilidades y reacciones).</li>
 *   <li><b>Pasivas de afinidad</b>: el elemento con el que naciste te da un rasgo siempre activo, que mejora con su maestría.</li>
 *   <li><b>Despertar elemental</b> (Shift + C, maestría 10): aura del elemento, golpes y artes potenciados y una explosión final.</li>
 * </ul>
 * Todo usa los mismos efectos, debilidades y reacciones que el Telar ({@link ElementalMagic}) y da maestría del elemento.
 */
@EventBusSubscriber(modid = DraxAtomic.MOD_ID)
public final class ElementalArts {
    public static final int ACTION_ART = 20;
    public static final int ACTION_NEXT = 21;
    public static final int ACTION_PREV = 22;
    public static final int ACTION_IMBUE = 23;
    public static final int ACTION_AWAKEN = 24;

    private static final int ART_COST = 10;
    private static final int IMBUE_COST = 20;
    private static final int AWAKEN_COST = 50;
    private static final int ART_COOLDOWN = 16;
    private static final int AWAKEN_TICKS = 20 * 20;
    private static final int AWAKEN_COOLDOWN = 20 * 180;
    public static final int AWAKEN_LEVEL = 10;

    private record Timed(Element element, long until) {}
    private record Imbuement(Element element, long until, int duration) {}

    private static final Map<UUID, Integer> SELECTED = new HashMap<>();
    private static final Map<UUID, Imbuement> IMBUE = new HashMap<>();
    private static final Map<UUID, Timed> AWAKEN = new HashMap<>();
    private static final Map<String, Long> COOLDOWNS = new HashMap<>();

    private ElementalArts() {}

    // ================================================================ estado

    /** Elemento elegido para las artes: el que eligió si lo conoce, si no su afinidad, si no el primero que conozca. */
    public static Element selected(ServerPlayer player) {
        MagicState s = Magic.state(player);
        Integer pick = SELECTED.get(player.getUUID());
        if (pick != null && pick >= 0 && pick < Element.values().length && s.knows(Element.values()[pick])) return Element.values()[pick];
        Element affinity = s.affinityElement();
        if (affinity != null) return affinity;
        for (Element e : Element.values()) if (s.knows(e)) return e;
        return null;
    }

    public static Element awakened(Player player) {
        Timed t = AWAKEN.get(player.getUUID());
        return t != null && player.level().getGameTime() < t.until() ? t.element() : null;
    }

    private static Element imbued(Player player) {
        Imbuement t = IMBUE.get(player.getUUID());
        return t != null && player.level().getGameTime() < t.until() ? t.element() : null;
    }

    private static boolean onCooldown(ServerPlayer player, String what) {
        Long until = COOLDOWNS.get(player.getUUID() + "/" + what);
        return until != null && player.level().getGameTime() < until;
    }

    private static long cooldownLeft(ServerPlayer player, String what) {
        Long until = COOLDOWNS.get(player.getUUID() + "/" + what);
        return until == null ? 0 : Math.max(0, until - player.level().getGameTime());
    }

    private static void setCooldown(ServerPlayer player, String what, int ticks) {
        COOLDOWNS.put(player.getUUID() + "/" + what, player.level().getGameTime() + ticks);
    }

    private static Component name(Element e) {
        return Component.translatable("element.draxatomic." + e.id()).withColor(e.color());
    }

    /** Potencia del elemento para este jugador: maestría, +25 % si es su afinidad y +30 % si está despertado. */
    private static float power(ServerPlayer player, Element e) {
        float p = Mastery.powerFactor(Mastery.level(player, e));
        if (Magic.state(player).affinityElement() == e) p *= 1.25F;
        if (awakened(player) == e) p *= 1.3F;
        p *= ManaWorld.elementFactor(player, e) * MageBody.elementFactor(player, e) * MageBody.powerFactor(player);
        return p;
    }

    // ================================================================ acciones (llegan desde Magic.handle)

    static void handle(ServerPlayer player, int action) {
        switch (action) {
            case ACTION_ART -> castArt(player);
            case ACTION_NEXT -> cycle(player, 1);
            case ACTION_PREV -> cycle(player, -1);
            case ACTION_IMBUE -> imbue(player);
            case ACTION_AWAKEN -> awaken(player);
            default -> {}
        }
    }

    private static void cycle(ServerPlayer player, int step) {
        MagicState s = Magic.state(player);
        Element current = selected(player);
        if (current == null) {
            player.sendOverlayMessage(Component.translatable("arts.draxatomic.none").withStyle(ChatFormatting.GRAY));
            return;
        }
        int n = Element.values().length;
        int at = current.ordinal();
        for (int i = 0; i < n; i++) {
            at = Math.floorMod(at + step, n);
            if (s.knows(Element.values()[at])) break;
        }
        SELECTED.put(player.getUUID(), at);
        Element e = Element.values()[at];
        player.sendOverlayMessage(Component.translatable("arts.draxatomic.selected", name(e),
                Component.translatable("art.draxatomic." + e.id()), Mastery.level(player, e)));
    }

    // ================================================================ 1. Artes elementales

    private static void castArt(ServerPlayer player) {
        Element e = selected(player);
        if (e == null) {
            player.sendOverlayMessage(Component.translatable("arts.draxatomic.none").withStyle(ChatFormatting.GRAY));
            return;
        }
        if (onCooldown(player, "art")) return;
        Component why = MageBody.blocked(player, e);
        if (why != null) {
            player.sendOverlayMessage(why);
            return;
        }
        int level = Mastery.level(player, e);
        int cost = Math.max(1, Math.round(ART_COST * Mastery.costFactor(level) * (e.fused() ? 1.4F : 1.0F) * (awakened(player) == e ? 0.5F : 1.0F)));
        if (!Mana.spend(player, cost)) {
            player.sendOverlayMessage(Component.translatable("arts.draxatomic.no_mana", cost).withStyle(ChatFormatting.RED));
            return;
        }
        Mana.sync(player);
        setCooldown(player, "art", ART_COOLDOWN);
        ServerLevel level0 = (ServerLevel) player.level();
        float damage = 5.0F * power(player, e) * (e.fused() ? 1.3F : 1.0F) * MageBody.release(player);
        Element actual = e == Element.CHAOS ? randomBase(player) : e;
        MagicCircle.cast(level0, player, actual.color());
        art(level0, player, actual, e, damage);
        Mastery.gain(player, e, 0.5F, null);
    }

    private static Element randomBase(ServerPlayer player) {
        Element[] base = java.util.Arrays.stream(Element.values()).filter(x -> !x.fused() && x != Element.AETHER).toArray(Element[]::new);
        return base[player.getRandom().nextInt(base.length)];
    }

    private static void art(ServerLevel level, ServerPlayer player, Element e, Element origin, float damage) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        switch (e) {
            case FIRE -> { // Lanza de fuego: atraviesa y quema.
                for (LivingEntity t : line(level, player, 20, 0.8F)) hit(level, player, t, origin, Element.FIRE, damage);
                trail(level, eye, clip(level, player, 20), Element.FIRE);
                sound(level, player, SoundEvents.BLAZE_SHOOT, 1.0F);
            }
            case WATER -> { // Chorro: empuja lejos y apaga el fuego (también el tuyo).
                player.clearFire();
                for (LivingEntity t : cone(level, player, 8, 0.75)) {
                    hit(level, player, t, origin, Element.WATER, damage * 0.7F);
                    push(t, look.scale(1.6), 0.3);
                }
                trail(level, eye, eye.add(look.scale(8)), Element.WATER);
                sound(level, player, SoundEvents.GENERIC_SPLASH, 1.2F);
            }
            case EARTH -> { // Púas de tierra donde miras: daño y lanzan hacia arriba.
                Vec3 at = clip(level, player, 16);
                for (LivingEntity t : around(level, player, at, 3.0)) {
                    hit(level, player, t, origin, Element.EARTH, damage * 1.1F);
                    push(t, Vec3.ZERO, 0.9);
                }
                burst(level, at, Element.EARTH, 30, 1.5);
                level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y, at.z, 1, 0, 0, 0, 0);
                sound(level, player, SoundEvents.ROOTED_DIRT_BREAK, 0.8F);
            }
            case WIND -> { // Ráfaga: te impulsa hacia adelante y barre lo que tienes delante.
                Vec3 dash = look.multiply(1, 0.35, 1).normalize().scale(1.6);
                player.push(dash.x, Math.max(0.3, dash.y), dash.z);
                player.hurtMarked = true;
                player.resetFallDistance();
                for (LivingEntity t : cone(level, player, 6, 0.6)) {
                    hit(level, player, t, origin, Element.WIND, damage * 0.8F);
                }
                burst(level, player.position().add(0, 1, 0), Element.WIND, 25, 1.0);
                sound(level, player, SoundEvents.BREEZE_SHOOT, 1.2F);
            }
            case LIGHTNING -> { // Rayo: golpea al primero y salta a los cercanos.
                LivingEntity t = first(level, player, 24);
                Vec3 to = t != null ? t.getBoundingBox().getCenter() : clip(level, player, 24);
                trail(level, eye, to, Element.LIGHTNING);
                if (t != null) hit(level, player, t, origin, Element.LIGHTNING, damage * 1.2F);
                sound(level, player, SoundEvents.TRIDENT_THUNDER.value(), 0.6F);
            }
            case SHADOW -> { // Paso sombra: te teletransportas adonde miras y el siguiente golpe ciega.
                Vec3 to = clip(level, player, 12).subtract(look.scale(0.8));
                burst(level, player.position().add(0, 1, 0), Element.SHADOW, 25, 0.6);
                player.teleportTo(to.x, to.y, to.z);
                player.resetFallDistance();
                burst(level, to.add(0, 1, 0), Element.SHADOW, 25, 0.6);
                for (LivingEntity t : around(level, player, to, 2.5)) hit(level, player, t, origin, Element.SHADOW, damage * 0.8F);
                sound(level, player, SoundEvents.ENDERMAN_TELEPORT, 0.8F);
            }
            case LIGHT -> { // Destello: ciega a los enemigos cercanos y te cura (y a tus aliados).
                for (LivingEntity t : around(level, player, player.position(), 6.0)) hit(level, player, t, origin, Element.LIGHT, damage * 0.6F);
                float heal = 2.0F + damage * 0.4F;
                player.heal(heal);
                for (LivingEntity ally : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(6),
                        a -> a != player && SlimeSkills.isFriend(a, player))) {
                    ally.heal(heal);
                }
                burst(level, player.position().add(0, 1, 0), Element.LIGHT, 50, 3.0);
                sound(level, player, SoundEvents.BEACON_POWER_SELECT, 1.6F);
            }
            case SLIME -> { // Látigo de slime: atrapa al primero y lo trae hacia ti.
                LivingEntity t = first(level, player, 14);
                Vec3 to = t != null ? t.getBoundingBox().getCenter() : clip(level, player, 14);
                trail(level, eye, to, Element.SLIME);
                if (t != null) {
                    hit(level, player, t, origin, Element.SLIME, damage * 0.8F);
                    push(t, player.position().subtract(t.position()).normalize().scale(1.3), 0.35);
                }
                sound(level, player, SoundEvents.SLIME_JUMP, 0.8F);
            }
            case POISON, WITHER, VOID, NATURE, ICE -> { // Zonas donde miras: veneno, marchitez, vacío, raíces o hielo.
                Vec3 at = clip(level, player, 16);
                double r = e == Element.ICE || e == Element.NATURE ? 3.5 : 3.0;
                for (LivingEntity t : around(level, player, at, r)) hit(level, player, t, origin, e, damage * 0.8F);
                if (e == Element.NATURE) player.heal(2.0F);
                burst(level, at, e, 45, r * 0.6);
                sound(level, player, e == Element.ICE ? SoundEvents.GLASS_BREAK : e == Element.NATURE ? SoundEvents.AZALEA_LEAVES_PLACE
                        : SoundEvents.WITHER_SHOOT, e == Element.WITHER ? 0.6F : 1.0F);
            }
            case GRAVITY -> { // Pozo de gravedad: atrae a todos hacia el punto y los aplasta.
                Vec3 at = clip(level, player, 16);
                for (LivingEntity t : around(level, player, at, 6.0)) {
                    push(t, at.subtract(t.position()).normalize().scale(0.9), 0.1);
                    hit(level, player, t, origin, Element.GRAVITY, damage * 0.7F);
                }
                burst(level, at, Element.GRAVITY, 40, 2.5);
                sound(level, player, SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), 0.7F);
            }
            case AETHER -> { // Rayo de éter: atraviesa, ignora resistencias y devuelve poder.
                for (LivingEntity t : line(level, player, 24, 0.6F)) hit(level, player, t, origin, Element.AETHER, damage);
                trail(level, eye, clip(level, player, 24), Element.AETHER);
                sound(level, player, SoundEvents.AMETHYST_BLOCK_CHIME, 1.6F);
            }
            case METAL -> { // Lluvia de esquirlas: en línea, atraviesa armaduras.
                for (LivingEntity t : line(level, player, 18, 1.0F)) hit(level, player, t, origin, Element.METAL, damage * 1.1F);
                trail(level, eye, clip(level, player, 18), Element.METAL);
                sound(level, player, SoundEvents.ANVIL_LAND, 1.6F);
            }
            case SOUND -> { // Onda sónica alrededor tuyo.
                for (LivingEntity t : around(level, player, player.position(), 7.0)) {
                    hit(level, player, t, origin, Element.SOUND, damage * 0.8F);
                    push(t, t.position().subtract(player.position()).normalize().scale(1.0), 0.3);
                }
                level.sendParticles(ParticleTypes.SONIC_BOOM, player.getX(), player.getY() + 1, player.getZ(), 1, 0, 0, 0, 0);
                sound(level, player, SoundEvents.WARDEN_SONIC_BOOM, 0.6F);
            }
            case TIME -> { // Detener el tiempo de un objetivo y acelerarte.
                LivingEntity t = first(level, player, 20);
                if (t != null) {
                    hit(level, player, t, origin, Element.TIME, damage * 0.6F);
                    t.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 100, 9));
                    t.setDeltaMovement(Vec3.ZERO);
                    t.hurtMarked = true;
                    trail(level, eye, t.getBoundingBox().getCenter(), Element.TIME);
                }
                player.addEffect(new MobEffectInstance(MobEffects.SPEED, 100, 1, false, false));
                sound(level, player, SoundEvents.BELL_BLOCK, 1.4F);
            }
            case CHAOS -> art(level, player, randomBase(player), origin, damage);
        }
        Vec3 ground = terrainPoint(level, player, e);
        if (ground != null) ElementalTerrain.art(level, player, e, ground);
    }

    /** Dónde cae cada arte sobre el terreno (null: no lo toca). */
    private static Vec3 terrainPoint(ServerLevel level, ServerPlayer player, Element e) {
        return switch (e) {
            case FIRE -> clip(level, player, 20);
            case WATER -> clip(level, player, 8);
            case EARTH, POISON, WITHER, VOID, NATURE, ICE, GRAVITY -> clip(level, player, 16);
            case WIND -> player.position().add(player.getLookAngle().multiply(1, 0, 1).scale(3));
            case LIGHTNING -> clip(level, player, 24);
            case LIGHT, SOUND -> player.position();
            case SLIME -> clip(level, player, 14);
            case METAL -> clip(level, player, 18);
            case TIME -> clip(level, player, 20);
            default -> null;
        };
    }

    /** Golpe de un arte (o de un arma imbuida): debilidades, efecto del elemento, reacciones y maestría. */
    private static void hit(ServerLevel level, ServerPlayer player, LivingEntity t, Element origin, Element e, float damage) {
        if (t == player || SlimeSkills.isFriend(t, player)) return;
        float f = e == Element.AETHER ? 1.0F : ElementalMagic.factor(t, e);
        if (f >= 1.5F) level.sendParticles(ParticleTypes.CRIT, t.getX(), t.getY() + t.getBbHeight(), t.getZ(), 10, 0.3, 0.3, 0.3, 0.2);
        Set<Element> set = EnumSet.of(e);
        Element awake = awakened(player);
        if (awake != null) set.add(awake);
        t.invulnerableTime = 0;
        if (damage * f > 0 && t.hurtServer(level, level.damageSources().indirectMagic(player, player), damage * f)) {
            ElementalMagic.onHit(level, player, t, set, damage * f, 1.0F);
            List<ElementalMagic.Reaction> reactions = ElementalMagic.reactions(set);
            if (!reactions.isEmpty()) ElementalMagic.onImpact(level, player, t.position(), reactions, damage);
            if (t instanceof Enemy) Mastery.gain(player, origin, 1, t);
        }
    }

    // ================================================================ 2. Imbuir el arma

    private static void imbue(ServerPlayer player) {
        Element e = selected(player);
        if (e == null) {
            player.sendOverlayMessage(Component.translatable("arts.draxatomic.none").withStyle(ChatFormatting.GRAY));
            return;
        }
        Component why = MageBody.blocked(player, e);
        if (why != null) {
            player.sendOverlayMessage(why);
            return;
        }
        if (!Mana.spend(player, IMBUE_COST)) {
            player.sendOverlayMessage(Component.translatable("arts.draxatomic.no_mana", IMBUE_COST).withStyle(ChatFormatting.RED));
            return;
        }
        Mana.sync(player);
        int level = Mastery.level(player, e);
        int ticks = 20 * (30 + 3 * level);
        Imbuement effect = new Imbuement(e, player.level().getGameTime() + ticks, ticks);
        IMBUE.put(player.getUUID(), effect);
        syncImbue(player);
        ServerLevel server = (ServerLevel) player.level();
        burst(server, player.position().add(0, 1, 0), e, 30, 0.6);
        sound(server, player, SoundEvents.ENCHANTMENT_TABLE_USE, 1.3F);
        player.sendOverlayMessage(Component.translatable("arts.draxatomic.imbued", name(e), ticks / 20));
    }

    /** Golpes cuerpo a cuerpo: el elemento imbuido (o despertado) suma daño según debilidades. */
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity target = event.getEntity();
        DamageSource source = event.getSource();

        // Pasivas defensivas de la afinidad.
        if (target instanceof ServerPlayer self) {
            Element passive = passiveElement(self);
            if (passive != null && source.is(DamageTypeTags.IS_FALL)) {
                if (passive == Element.SLIME || passive == Element.GRAVITY) event.setCanceled(true);
                else if (passive == Element.WIND) event.setAmount(event.getAmount() * 0.5F);
            }
            if (passive == Element.VOID && source.is(DamageTypeTags.WITCH_RESISTANT_TO)) event.setAmount(event.getAmount() * 0.75F);
            if (passive == Element.FIRE && source.is(DamageTypeTags.IS_FIRE)) event.setCanceled(true);
        }

        if (!(source.getEntity() instanceof ServerPlayer player) || source.getDirectEntity() != player) return;
        if (!source.is(DamageTypeTags.IS_PLAYER_ATTACK)) return;
        Element e = imbued(player);
        if (e == null) e = awakened(player);
        if (e == null || SlimeSkills.isFriend(target, player)) return;
        float f = e == Element.AETHER ? 1.0F : ElementalMagic.factor(target, e);
        float bonus = 2.0F * power(player, e);
        event.setAmount((event.getAmount() + bonus) * Math.max(0.5F, f));
    }

    /** Después del golpe: efecto del elemento, reacciones y maestría. */
    @SubscribeEvent
    public static void onDamaged(LivingDamageEvent.Post event) {
        DamageSource source = event.getSource();
        if (!(source.getEntity() instanceof ServerPlayer player) || source.getDirectEntity() != player) return;
        if (!source.is(DamageTypeTags.IS_PLAYER_ATTACK)) return;
        LivingEntity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel level) || SlimeSkills.isFriend(target, player)) return;
        Set<Element> set = EnumSet.noneOf(Element.class);
        Element imbue = imbued(player);
        Element awake = awakened(player);
        if (imbue != null) set.add(imbue == Element.CHAOS ? randomBase(player) : imbue);
        if (awake != null) set.add(awake == Element.CHAOS ? randomBase(player) : awake);
        if (set.isEmpty()) return;
        ElementalMagic.onHit(level, player, target, set, event.getHealthDamage(), 0.7F);
        if (imbue != null) {
            Vec3 contact = target.getBoundingBox().getCenter();
            burst(level, contact, imbue, 7, 0.25);
        }
        List<ElementalMagic.Reaction> reactions = ElementalMagic.reactions(set);
        if (!reactions.isEmpty()) ElementalMagic.onImpact(level, player, target.position(), reactions, event.getHealthDamage());
        if (target instanceof Enemy) {
            if (imbue != null) Mastery.gain(player, imbue, 0.5F, target);
            if (awake != null && awake != imbue) Mastery.gain(player, awake, 0.5F, target);
        }
    }

    // ================================================================ 3. Pasivas de afinidad

    /** Elemento cuya pasiva está activa: la afinidad, o el despertado mientras dure. */
    private static Element passiveElement(ServerPlayer player) {
        Element awake = awakened(player);
        if (awake != null) return awake;
        return Magic.state(player).affinityElement();
    }

    private static void passive(ServerPlayer player, Element e, int level) {
        boolean strong = level >= 5;
        switch (e) {
            case FIRE -> effect(player, MobEffects.FIRE_RESISTANCE, 0);
            case WATER -> {
                effect(player, MobEffects.WATER_BREATHING, 0);
                if (player.isInWater()) effect(player, MobEffects.DOLPHINS_GRACE, 0);
            }
            case EARTH -> effect(player, MobEffects.RESISTANCE, strong ? 1 : 0);
            case WIND -> effect(player, MobEffects.SPEED, strong ? 1 : 0);
            case LIGHTNING -> effect(player, MobEffects.HASTE, strong ? 1 : 0);
            case SHADOW -> {
                effect(player, MobEffects.NIGHT_VISION, 0, 300);
                BlockPos pos = player.blockPosition();
                if (player.isShiftKeyDown() && player.level().getBrightness(LightLayer.BLOCK, pos) < 8
                        && (player.level().getBrightness(LightLayer.SKY, pos) < 8 || !player.level().isBrightOutside())) {
                    effect(player, MobEffects.INVISIBILITY, 0);
                }
            }
            case LIGHT -> {
                if (player.level().isBrightOutside() && player.level().canSeeSky(player.blockPosition())) {
                    effect(player, MobEffects.REGENERATION, strong ? 1 : 0);
                }
            }
            case SLIME -> effect(player, MobEffects.JUMP_BOOST, strong ? 1 : 0);
            case POISON -> {
                player.removeEffect(MobEffects.POISON);
                if (strong) effect(player, MobEffects.STRENGTH, 0);
            }
            case WITHER -> {
                player.removeEffect(MobEffects.WITHER);
                if (strong) effect(player, MobEffects.ABSORPTION, 0);
            }
            case VOID -> {
                if (strong) effect(player, MobEffects.SLOW_FALLING, 0, 40);
            }
            case GRAVITY -> {
                // Agachado en el aire: caes lento.
                if (player.isShiftKeyDown() && !player.onGround()) effect(player, MobEffects.SLOW_FALLING, 0);
            }
            case AETHER -> {
                Mana.restore(player, strong ? 2 : 1);
                Mana.sync(player);
            }
            case ICE -> effect(player, MobEffects.RESISTANCE, 0);
            case NATURE -> effect(player, MobEffects.REGENERATION, 0);
            case METAL -> effect(player, MobEffects.RESISTANCE, 1);
            case SOUND -> effect(player, MobEffects.SPEED, 0);
            case TIME -> {
                effect(player, MobEffects.SPEED, 1);
                effect(player, MobEffects.HASTE, 1);
            }
            case CHAOS -> effect(player, MobEffects.STRENGTH, 0);
        }
    }

    private static void effect(ServerPlayer player, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect, int amp) {
        effect(player, effect, amp, 60);
    }

    private static void effect(ServerPlayer player, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect, int amp, int ticks) {
        MobEffectInstance current = player.getEffect(effect);
        if (current == null || current.getAmplifier() < amp || current.getDuration() < ticks - 30) {
            player.addEffect(new MobEffectInstance(effect, ticks, amp, true, false, true));
        }
    }

    // ================================================================ 4. Despertar elemental

    private static void awaken(ServerPlayer player) {
        Element e = selected(player);
        if (e == null) return;
        if (awakened(player) != null) {
            player.sendOverlayMessage(Component.translatable("arts.draxatomic.awaken.active").withStyle(ChatFormatting.GRAY));
            return;
        }
        Component why = MageBody.blocked(player, e);
        if (why != null) {
            player.sendOverlayMessage(why);
            return;
        }
        int level = Mastery.level(player, e);
        if (level < AWAKEN_LEVEL) {
            player.sendOverlayMessage(Component.translatable("arts.draxatomic.awaken.locked", name(e), level, AWAKEN_LEVEL)
                    .withStyle(ChatFormatting.GRAY));
            return;
        }
        if (onCooldown(player, "awaken")) {
            player.sendOverlayMessage(Component.translatable("arts.draxatomic.awaken.cooldown", (cooldownLeft(player, "awaken") + 19) / 20)
                    .withStyle(ChatFormatting.GRAY));
            return;
        }
        if (!Mana.spend(player, AWAKEN_COST)) {
            player.sendOverlayMessage(Component.translatable("arts.draxatomic.no_mana", AWAKEN_COST).withStyle(ChatFormatting.RED));
            return;
        }
        Mana.sync(player);
        long now = player.level().getGameTime();
        AWAKEN.put(player.getUUID(), new Timed(e, now + AWAKEN_TICKS));
        setCooldown(player, "awaken", AWAKEN_COOLDOWN);
        ServerLevel level0 = (ServerLevel) player.level();
        burst(level0, player.position().add(0, 1, 0), e, 80, 1.5);
        sound(level0, player, SoundEvents.BEACON_ACTIVATE, 1.2F);
        level0.getServer().getPlayerList().broadcastSystemMessage(
                Component.translatable("arts.draxatomic.awaken.start", player.getDisplayName(), name(e)), false);
        Achievements.grant(player, "elemental_awakening");
    }

    /** Fin del despertar: explosión del elemento alrededor. */
    private static void awakenEnd(ServerPlayer player, Element e) {
        ServerLevel level = (ServerLevel) player.level();
        float damage = 10.0F * power(player, e);
        for (LivingEntity t : around(level, player, player.position(), 7.0)) {
            hit(level, player, t, e, e == Element.CHAOS ? randomBase(player) : e, damage);
            push(t, t.position().subtract(player.position()).normalize().scale(1.2), 0.5);
        }
        burst(level, player.position().add(0, 1, 0), e, 120, 3.5);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, player.getX(), player.getY() + 1, player.getZ(), 1, 0, 0, 0, 0);
        sound(level, player, SoundEvents.GENERIC_EXPLODE.value(), 0.9F);
        player.sendOverlayMessage(Component.translatable("arts.draxatomic.awaken.end", name(e)));
    }

    // ================================================================ tick

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ServerLevel level = (ServerLevel) player.level();
        long now = level.getGameTime();
        Imbuement imbuement = IMBUE.get(player.getUUID());
        if (imbuement != null && now >= imbuement.until()) {
            IMBUE.remove(player.getUUID());
            syncImbue(player);
            player.sendOverlayMessage(Component.translatable("arts.draxatomic.imbue_end").withStyle(ChatFormatting.GRAY));
            imbuement = null;
        }
        if (player.isSpectator()) return;

        // Despertar: aura y daño a los cercanos cada segundo; al terminar, explosión.
        Timed awake = AWAKEN.get(player.getUUID());
        if (awake != null) {
            if (now >= awake.until()) {
                AWAKEN.remove(player.getUUID());
                awakenEnd(player, awake.element());
            } else {
                if (now % 2 == 0) burst(level, player.position().add(0, 1, 0), awake.element(), 4, 0.6);
                if (now % 20 == 0) {
                    float dmg = 2.0F * power(player, awake.element());
                    for (LivingEntity t : around(level, player, player.position(), 4.0)) {
                        if (t instanceof Enemy) hit(level, player, t, awake.element(),
                                awake.element() == Element.CHAOS ? randomBase(player) : awake.element(), dmg);
                    }
                }
            }
        }
        if (imbuement != null && player.isAlive() && !player.getMainHandItem().isEmpty() && player.tickCount % 3 == 0) {
            weaponAura(level, player, imbuement.element(), now);
        }

        // Pasiva de afinidad cada segundo.
        if (now % 20 == 0) {
            Element passive = passiveElement(player);
            if (passive != null) passive(player, passive, Mastery.level(player, passive));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        IMBUE.remove(id);
        AWAKEN.remove(id);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) syncImbue(player);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) syncImbue(player);
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) syncImbue(player);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        IMBUE.clear();
    }

    private static void syncImbue(ServerPlayer player) {
        Imbuement effect = IMBUE.get(player.getUUID());
        PacketDistributor.sendToPlayer(player, effect == null ? ImbuePayload.EMPTY
                : new ImbuePayload(effect.element().ordinal(), effect.until(), effect.duration()));
    }

    private static void weaponAura(ServerLevel level, ServerPlayer player, Element element, long now) {
        float swing = player.getAttackAnim(1.0F);
        double sideSign = player.getMainArm() == HumanoidArm.RIGHT ? 1.0 : -1.0;
        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 side = new Vec3(-forward.z, 0, forward.x).scale(sideSign);
        Vec3 hand = player.getEyePosition().add(0, -0.78, 0)
                .add(forward.scale(0.48 + swing * 0.2)).add(side.scale(0.33 - swing * 0.18));
        Vec3 blade = forward.scale(0.48).add(0, 0.12 - swing * 0.35, 0);
        DustParticleOptions glow = new DustParticleOptions(element.color(), 0.8F);
        for (int i = 0; i < 3; i++) {
            double phase = now * 0.45 + i * 2.1;
            Vec3 point = hand.add(blade.scale(i * 0.42)).add(side.scale(Math.cos(phase) * 0.08))
                    .add(0, Math.sin(phase) * 0.08, 0);
            level.sendParticles(glow, point.x, point.y, point.z, 1, 0.025, 0.025, 0.025, 0);
        }
        Vec3 tip = hand.add(blade);
        if (now % 2 == 0) {
            var particle = element == Element.FIRE ? ParticleTypes.SMALL_FLAME : ElementalMagic.particle(element);
            level.sendParticles(particle, tip.x, tip.y, tip.z, 1, 0.045, 0.055, 0.045, 0.005);
        }
    }

    // ================================================================ utilidades

    private static Vec3 clip(ServerLevel level, ServerPlayer player, double range) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(range));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.MISS ? end : hit.getLocation();
    }

    /** Enemigos a lo largo de la mirada (hasta chocar con un bloque). */
    private static List<LivingEntity> line(ServerLevel level, ServerPlayer player, double range, float width) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = clip(level, player, range);
        Vec3 dir = end.subtract(eye);
        double len = dir.length();
        List<LivingEntity> out = new ArrayList<>();
        if (len < 1.0E-3) return out;
        Vec3 n = dir.scale(1.0 / len);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(eye, end).inflate(width + 1.0),
                e -> e != player && e.isAlive() && !SlimeSkills.isFriend(e, player))) {
            Vec3 to = e.getBoundingBox().getCenter().subtract(eye);
            double along = to.dot(n);
            if (along < 0 || along > len) continue;
            if (to.subtract(n.scale(along)).length() <= width + e.getBbWidth() / 2) out.add(e);
        }
        out.sort((a, b) -> Double.compare(a.distanceToSqr(player), b.distanceToSqr(player)));
        return out;
    }

    private static LivingEntity first(ServerLevel level, ServerPlayer player, double range) {
        List<LivingEntity> list = line(level, player, range, 0.8F);
        return list.isEmpty() ? null : list.get(0);
    }

    private static List<LivingEntity> cone(ServerLevel level, ServerPlayer player, double range, double minDot) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(range),
                e -> e != player && e.isAlive() && !SlimeSkills.isFriend(e, player))) {
            Vec3 to = e.getBoundingBox().getCenter().subtract(eye);
            if (to.length() <= range && look.dot(to.normalize()) >= minDot) out.add(e);
        }
        return out;
    }

    private static List<LivingEntity> around(ServerLevel level, ServerPlayer player, Vec3 at, double radius) {
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(radius),
                e -> e != player && e.isAlive() && !SlimeSkills.isFriend(e, player) && e.position().distanceTo(at) <= radius + 1.0);
    }

    private static void push(LivingEntity e, Vec3 horizontal, double up) {
        e.push(horizontal.x, up, horizontal.z);
        e.hurtMarked = true;
    }

    private static void trail(ServerLevel level, Vec3 from, Vec3 to, Element e) {
        Vec3 d = to.subtract(from);
        int steps = (int) Math.max(2, d.length() * 3);
        for (int i = 0; i <= steps; i++) {
            Vec3 p = from.add(d.scale(i / (double) steps));
            level.sendParticles(ElementalMagic.particle(e), p.x, p.y, p.z, 1, 0.03, 0.03, 0.03, 0.0);
        }
    }

    private static void burst(ServerLevel level, Vec3 at, Element e, int count, double spread) {
        level.sendParticles(ElementalMagic.particle(e), at.x, at.y, at.z, count, spread, spread * 0.6, spread, 0.05);
    }

    private static void sound(ServerLevel level, ServerPlayer player, net.minecraft.sounds.SoundEvent sound, float pitch) {
        level.playSound(null, player.getX(), player.getY(), player.getZ(), sound, SoundSource.PLAYERS, 1.0F, pitch);
    }
}
