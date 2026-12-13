package com.draxer.atomic;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;

/**
 * Lo que hace cada elemento al golpear, las debilidades y resistencias de los enemigos y las
 * reacciones entre elementos de un mismo tejido.
 */
public final class ElementalMagic {
    private static final int WET_TICKS = 100;
    private static final DeferredHolder<AttachmentType<?>, AttachmentType<Long>> WET_UNTIL =
            Mana.ATTACHMENTS.register("wet_until", () -> AttachmentType.builder(() -> 0L).build());

    private ElementalMagic() {}

    // ================================================================ reacciones

    public enum Reaction {
        /** Fuego + agua: el vapor estalla y ciega. */
        STEAM("steam", Element.FIRE, Element.WATER),
        /** Fuego + viento: el fuego se propaga a todo lo cercano. */
        FIRESTORM("firestorm", Element.FIRE, Element.WIND),
        /** Agua + rayo: la descarga salta a todos los mojados alrededor y los paraliza. */
        ELECTROCUTION("electrocution", Element.WATER, Element.LIGHTNING),
        /** Tierra + agua: un lodazal que atrapa. */
        MUD("mud", Element.EARTH, Element.WATER),
        /** Tierra + fuego: magma, más daño y quemadura larga. */
        MAGMA("magma", Element.EARTH, Element.FIRE),
        /** Viento + rayo: cae un rayo de verdad. */
        TEMPEST("tempest", Element.WIND, Element.LIGHTNING),
        /** Vacío + gravedad: un agujero negro que traga a los enemigos unos segundos. */
        BLACK_HOLE("black_hole", Element.VOID, Element.GRAVITY),
        /** Luz + sombra: eclipse, daño enorme y ceguera. */
        ECLIPSE("eclipse", Element.LIGHT, Element.SHADOW),
        /** Veneno + wither: putrefacción, ambos más fuertes y largos. */
        ROT("rot", Element.POISON, Element.WITHER),
        /** Gravedad + tierra: un meteoro aplasta la zona. */
        METEOR("meteor", Element.GRAVITY, Element.EARTH),
        /** Éter + vacío: energía pura contra la nada; se aniquilan en una explosión enorme. */
        ANNIHILATION("annihilation", Element.AETHER, Element.VOID),
        /** Éter + luz: resplandor que te cura a ti y a tus aliados y quema a los no-muertos. */
        RADIANCE("radiance", Element.AETHER, Element.LIGHT),
        /** Éter + rayo: plasma que quema y salta a todo lo cercano. */
        PLASMA("plasma", Element.AETHER, Element.LIGHTNING),
        /** Hielo + fuego: choque térmico, todo se resquebraja. */
        THERMAL_SHOCK("thermal_shock", Element.ICE, Element.FIRE),
        /** Naturaleza + veneno: espinas venenosas alrededor. */
        VENOM_THORNS("venom_thorns", Element.NATURE, Element.POISON),
        /** Metal + gravedad: lluvia de cuchillas desde el cielo. */
        BLADE_RAIN("blade_rain", Element.METAL, Element.GRAVITY),
        /** Sonido + viento: un grito que empuja todo lejos. */
        SHOUT("shout", Element.SOUND, Element.WIND),
        /** Tiempo + vacío: estasis, los enemigos quedan detenidos en el tiempo. */
        STASIS("stasis", Element.TIME, Element.VOID);

        private final String id;
        private final Element a;
        private final Element b;

        Reaction(String id, Element a, Element b) {
            this.id = id;
            this.a = a;
            this.b = b;
        }

        public String id() {
            return id;
        }

        public Element a() {
            return a;
        }

        public Element b() {
            return b;
        }
    }

    public static List<Reaction> reactions(Set<Element> elements) {
        List<Reaction> list = new ArrayList<>();
        for (Reaction r : Reaction.values()) if (elements.contains(r.a()) && elements.contains(r.b())) list.add(r);
        return list;
    }

    public static List<Reaction> reactions(List<Element> elements) {
        return reactions(Set.copyOf(elements));
    }

    // ================================================================ debilidades

    private static String id(LivingEntity e) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
    }

    static boolean vampiric(LivingEntity e) {
        return e instanceof VampireEntity || e instanceof BloodLordEntity
                || e instanceof BeastEntity b && (b.beast() == BeastEntity.Beast.BLOOD_HOUND || b.beast() == BeastEntity.Beast.BLOOD_BAT);
    }

    /** Multiplicador de daño de un elemento contra este enemigo (2 = débil, 0,25 = resiste, 0 = inmune). */
    public static float factor(LivingEntity e, Element el) {
        boolean undead = BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(e.getType()).is(EntityTypeTags.UNDEAD);
        boolean vamp = vampiric(e);
        boolean flying = e.isNoGravity() || e instanceof BeastEntity bf && bf.beast().flyer();
        return switch (el) {
            case FIRE -> e.fireImmune() ? 0.25F : vamp || e instanceof BeastEntity b && (b.beast() == BeastEntity.Beast.CHIMERA
                    || b.beast() == BeastEntity.Beast.CHIMERA_ALPHA || b.beast() == BeastEntity.Beast.SLIME_GOLEM) ? 1.5F : 1.0F;
            case WATER -> e.isSensitiveToWater() ? 2.0F : e.fireImmune() ? 1.5F : 1.0F;
            case EARTH -> flying ? 0.5F : 1.0F;
            case WIND, GRAVITY -> flying ? 1.75F : 1.0F;
            case LIGHTNING -> e.isInWaterOrRain() ? 1.5F : 1.0F;
            case LIGHT -> vamp || e instanceof BeastEntity b && b.beast() == BeastEntity.Beast.SHADOW_BEAST ? 2.0F : undead ? 1.75F : 1.0F;
            case SHADOW -> e instanceof BeastEntity b && b.beast() == BeastEntity.Beast.SHADOW_BEAST ? 0.0F : vamp ? 0.5F : 1.0F;
            case SLIME -> e instanceof BeastEntity b && b.beast() == BeastEntity.Beast.SLIME_GOLEM ? 0.25F : 1.0F;
            case POISON -> undead ? 0.25F : e instanceof BeastEntity b && b.beast() == BeastEntity.Beast.CHIMERA ? 0.5F : 1.0F;
            case WITHER -> undead ? 0.0F : 1.0F;
            case VOID -> e instanceof BeastEntity b && b.beast() == BeastEntity.Beast.MANA_WRAITH ? 2.0F
                    : e instanceof RoundsKnightEntity k && k.rank() == RoundsKnightEntity.Rank.VOID ? 0.25F : 1.0F;
            // Los espectros se alimentan de magia pura; el vacío no la soporta.
            case AETHER -> e instanceof BeastEntity b && b.beast() == BeastEntity.Beast.MANA_WRAITH ? 0.0F
                    : e instanceof RoundsKnightEntity k && k.rank() == RoundsKnightEntity.Rank.VOID ? 1.75F : 1.1F;
            // Fusiones: más fuertes de base (son dos elementos en una pieza).
            case ICE -> e.fireImmune() ? 1.75F : !e.canFreeze() || id(e).equals("minecraft:stray") || id(e).equals("minecraft:snow_golem")
                    || id(e).equals("minecraft:polar_bear") ? 0.25F : 1.2F;
            case NATURE -> undead || vamp ? 1.5F : 1.2F;
            case METAL -> id(e).equals("minecraft:iron_golem") ? 0.5F : 1.2F + Math.min(0.6F, e.getArmorValue() * 0.03F);
            case SOUND -> id(e).equals("minecraft:warden") ? 0.0F : 1.2F;
            case TIME -> 1.2F;
            case CHAOS -> 0.5F + e.getRandom().nextFloat() * 1.6F;
        };
    }

    /** El multiplicador de todos los elementos del tejido juntos. */
    public static float factor(LivingEntity e, Set<Element> elements) {
        float f = 1.0F;
        boolean pure = elements.contains(Element.AETHER);
        for (Element el : elements) {
            float k = factor(e, el);
            // El éter ignora las resistencias de los demás elementos (pero no la suya propia).
            if (pure && el != Element.AETHER && k < 1.0F) k = 1.0F;
            f *= k;
        }
        return Math.max(0.0F, Math.min(3.0F, f));
    }

    // ================================================================ al golpear

    /** Efectos de cada elemento sobre quien recibe el golpe. */
    static void onHit(ServerLevel level, ServerPlayer player, LivingEntity e, Set<Element> elements, float damage, float persist) {
        int t = (int) (60 * persist);
        boolean lightning = elements.contains(Element.LIGHTNING);
        boolean ice = elements.contains(Element.ICE);
        boolean water = elements.contains(Element.WATER);
        boolean reacted = false;
        if ((lightning || ice) && e.hasData(WET_UNTIL)) {
            // La marca vive en el objetivo y se retira antes de aplicar cualquier efecto.
            reacted = e.getData(WET_UNTIL) > level.getGameTime();
            e.removeData(WET_UNTIL);
        }
        // Una fórmula mixta conserva su reacción propia y no se prepara a sí misma.
        if (water && !lightning && !ice && e.isAlive()) {
            e.setData(WET_UNTIL, level.getGameTime() + WET_TICKS);
            level.sendParticles(ParticleTypes.SPLASH, e.getX(), e.getY() + e.getBbHeight() * 0.55, e.getZ(),
                    10, e.getBbWidth() * 0.3, 0.35, e.getBbWidth() * 0.3, 0.06);
        }
        boolean rot = elements.contains(Element.POISON) && elements.contains(Element.WITHER);
        for (Element el : elements) {
            switch (el) {
                case FIRE -> e.igniteForSeconds(elements.contains(Element.EARTH) ? 8.0F : 4.0F);
                case WATER -> {
                    e.clearFire();
                    e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, t / 2, 0));
                }
                case EARTH -> {
                    e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, t / 2, 2));
                    level.sendParticles(particle(Element.EARTH), e.getX(), e.getY() + 0.2, e.getZ(), 10, 0.4, 0.1, 0.4, 0.05);
                }
                case WIND -> {
                    Vec3 push = e.position().subtract(player.position()).multiply(1, 0, 1).normalize().scale(1.4);
                    e.push(push.x, 0.6, push.z);
                    e.hurtMarked = true;
                }
                case LIGHTNING -> {
                    boolean conductive = water || reacted;
                    chain(level, player, e, damage * 0.5F, conductive ? 6 : 2, conductive ? 6.0 : 4.0);
                    if (reacted) {
                        e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 5));
                        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, e.getX(), e.getY() + e.getBbHeight() * 0.55,
                                e.getZ(), 16, 0.3, 0.35, 0.3, 0.08);
                    }
                }
                case SHADOW -> e.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, t / 2, 0));
                case LIGHT -> e.addEffect(new MobEffectInstance(MobEffects.GLOWING, t * 2, 0));
                case SLIME -> e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, t, 1));
                case POISON -> e.addEffect(new MobEffectInstance(MobEffects.POISON, rot ? t * 2 : t, rot ? 2 : 1));
                case WITHER -> e.addEffect(new MobEffectInstance(MobEffects.WITHER, rot ? t * 2 : t, rot ? 2 : 0));
                case VOID -> e.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, t, 1));
                case GRAVITY -> {
                    if (!e.onGround()) e.push(0, -1.2, 0);
                    e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, t / 3, 3));
                    e.hurtMarked = true;
                }
                case ICE -> {
                    // Si ambas piezas están presentes, Rayo consume la única marca.
                    boolean frozen = reacted && !lightning && e.canFreeze();
                    e.setTicksFrozen(Math.max(e.getTicksFrozen(), e.getTicksRequiredToFreeze() + t + (frozen ? 60 : 0)));
                    e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, t / 2 + (frozen ? 40 : 0), frozen ? 6 : 4));
                    level.sendParticles(ParticleTypes.SNOWFLAKE, e.getX(), e.getY() + 1, e.getZ(),
                            frozen ? 26 : 12, 0.3, 0.5, 0.3, 0.02);
                }
                case NATURE -> {
                    e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 5));
                    player.heal(1.0F);
                    level.sendParticles(ParticleTypes.COMPOSTER, e.getX(), e.getY() + 0.2, e.getZ(), 10, 0.4, 0.2, 0.4, 0);
                }
                case METAL -> {
                    Vec3 pull = player.position().subtract(e.position()).normalize().scale(0.5);
                    e.push(pull.x, 0.1, pull.z);
                    e.hurtMarked = true;
                }
                case SOUND -> {
                    e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 20, 6));
                    e.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 80, 0));
                    level.sendParticles(ParticleTypes.NOTE, e.getX(), e.getY() + e.getBbHeight() + 0.3, e.getZ(), 5, 0.4, 0.2, 0.4, 1);
                    level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.0F, 1.4F);
                }
                case TIME -> {
                    e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, t, 8));
                    e.addEffect(new MobEffectInstance(MobEffects.MINING_FATIGUE, t, 2));
                    player.addEffect(new MobEffectInstance(MobEffects.SPEED, 60, 1, false, false));
                    player.addEffect(new MobEffectInstance(MobEffects.HASTE, 60, 1, false, false));
                    level.sendParticles(ParticleTypes.ENCHANT, e.getX(), e.getY() + 1, e.getZ(), 20, 0.4, 0.6, 0.4, 0.5);
                }
                case CHAOS -> {
                    // Un elemento base al azar.
                    Element[] base = java.util.Arrays.stream(Element.values()).filter(x -> !x.fused()).toArray(Element[]::new);
                    Element pick = base[e.getRandom().nextInt(base.length)];
                    if (pick != Element.LIGHTNING) onHit(level, player, e, java.util.EnumSet.of(pick), damage, persist);
                    level.sendParticles(ParticleTypes.WITCH, e.getX(), e.getY() + 1, e.getZ(), 12, 0.4, 0.5, 0.4, 0.05);
                }
                case AETHER -> {
                    // Disipa los efectos buenos del enemigo y devuelve parte del poder.
                    for (var effect : List.copyOf(e.getActiveEffects())) {
                        if (effect.getEffect().value().isBeneficial()) e.removeEffect(effect.getEffect());
                    }
                    Mana.restore(player, Math.max(1, Math.min(6, Math.round(damage * 0.1F))));
                    Mana.sync(player);
                    level.sendParticles(ModParticles.LIGHT_SHARD.value(), e.getX(), e.getY() + 1, e.getZ(), 10, 0.3, 0.5, 0.3, 0.05);
                }
            }
        }
        if (elements.contains(Element.WATER) && elements.contains(Element.LIGHTNING)) {
            e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 5));
        }
    }

    /** El rayo salta a enemigos cercanos. */
    private static void chain(ServerLevel level, ServerPlayer player, LivingEntity from, float damage, int jumps, double range) {
        int done = 0;
        for (LivingEntity next : level.getEntitiesOfClass(LivingEntity.class, from.getBoundingBox().inflate(range),
                o -> o != from && o != player && o.isAlive() && o instanceof Enemy && !SlimeSkills.isFriend(o, player))) {
            if (done++ >= jumps) break;
            Vec3 a = from.getBoundingBox().getCenter();
            Vec3 b = next.getBoundingBox().getCenter();
            for (int i = 0; i <= 8; i++) {
                Vec3 p = a.add(b.subtract(a).scale(i / 8.0));
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.x, p.y, p.z, 2, 0.05, 0.05, 0.05, 0);
            }
            next.invulnerableTime = 0;
            next.hurtServer(level, level.damageSources().indirectMagic(player, player), damage * factor(next, Element.LIGHTNING));
        }
        if (done > 0) level.playSound(null, from.getX(), from.getY(), from.getZ(), SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS, 0.6F, 1.6F);
    }

    // ================================================================ al impactar

    /** Reacciones en el punto de impacto. */
    static void onImpact(ServerLevel level, ServerPlayer player, Vec3 at, List<Reaction> reactions, float damage) {
        for (Reaction r : reactions) {
            switch (r) {
                case STEAM -> {
                    level.sendParticles(ParticleTypes.CLOUD, at.x, at.y + 1, at.z, 60, 2.0, 1.0, 2.0, 0.05);
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 1.5F, 0.6F);
                    area(level, player, at, 3.5, e -> {
                        hurt(level, player, e, damage * 0.6F);
                        e.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 60, 0));
                    });
                }
                case FIRESTORM -> {
                    level.sendParticles(ParticleTypes.FLAME, at.x, at.y + 1, at.z, 80, 3.0, 1.0, 3.0, 0.08);
                    area(level, player, at, 5.0, e -> {
                        e.igniteForSeconds(6.0F);
                        hurt(level, player, e, damage * 0.3F);
                    });
                }
                case MUD -> SpellWeaver.slowField(level, player, at, 4.0, 120);
                case MAGMA -> {
                    level.sendParticles(ParticleTypes.LAVA, at.x, at.y + 0.5, at.z, 20, 1.5, 0.2, 1.5, 0);
                    area(level, player, at, 3.0, e -> hurt(level, player, e, damage * 0.4F));
                }
                case TEMPEST -> {
                    var made = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("lightning_bolt")).create(level, EntitySpawnReason.TRIGGERED);
                    if (made instanceof LightningBolt bolt) {
                        bolt.snapTo(at.x, at.y, at.z, 0, 0);
                        bolt.setVisualOnly(true);
                        level.addFreshEntity(bolt);
                    }
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 2.0F, 1.0F);
                    area(level, player, at, 3.0, e -> hurt(level, player, e, damage * 0.8F));
                }
                case BLACK_HOLE -> SpellWeaver.blackHole(level, player, at, damage);
                case ECLIPSE -> {
                    Fx3D.ring(level, at.add(0, 1, 0), 3.0, 16, 16);
                    level.sendParticles(ParticleTypes.END_ROD, at.x, at.y + 1, at.z, 30, 1.5, 1.0, 1.5, 0.05);
                    level.sendParticles(ModParticles.SHADOW_SMOKE.value(), at.x, at.y + 1, at.z, 30, 1.5, 1.0, 1.5, 0.02);
                    area(level, player, at, 3.0, e -> {
                        hurt(level, player, e, damage * 0.5F);
                        e.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 80, 0));
                    });
                }
                case METEOR -> {
                    Fx3D.lance(level, at.add(0, 16, 0), at, "minecraft:magma_block");
                    level.sendParticles(ModParticles.SHOCKWAVE.value(), true, true, at.x, at.y + 0.5, at.z, 2, 0.5, 0.2, 0.5, 0);
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.6F, 0.6F);
                    area(level, player, at, 4.0, e -> {
                        hurt(level, player, e, damage * 0.7F);
                        e.push(0, 0.6, 0);
                        e.hurtMarked = true;
                    });
                }
                case ANNIHILATION -> {
                    Fx3D.shards(level, at.add(0, 1, 0), 14, 4.0, 24);
                    Fx3D.ring(level, at.add(0, 0.5, 0), 6.0, 20, 18);
                    level.sendParticles(ModParticles.SHOCKWAVE.value(), true, true, at.x, at.y + 1, at.z, 3, 1.0, 0.5, 1.0, 0);
                    level.sendParticles(ModParticles.LIGHT_SHARD.value(), true, false, at.x, at.y + 1, at.z, 80, 2.5, 1.5, 2.5, 0.3);
                    level.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y + 1, at.z, 80, 2.5, 1.5, 2.5, 0.3);
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 2.0F, 0.6F);
                    area(level, player, at, 5.5, e -> hurt(level, player, e, damage * 0.9F));
                }
                case RADIANCE -> {
                    level.sendParticles(ParticleTypes.END_ROD, at.x, at.y + 1, at.z, 60, 3.0, 1.2, 3.0, 0.05);
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.2F, 1.6F);
                    player.heal(4.0F);
                    for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(6), LivingEntity::isAlive)) {
                        if (e == player || SlimeSkills.isFriend(e, player)) e.heal(4.0F);
                        else if (BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(e.getType()).is(EntityTypeTags.UNDEAD) || vampiric(e)) hurt(level, player, e, damage * 0.6F);
                    }
                }
                case THERMAL_SHOCK -> {
                    Fx3D.shards(level, at.add(0, 1, 0), 10, 3.0, 20);
                    level.sendParticles(ParticleTypes.SNOWFLAKE, at.x, at.y + 1, at.z, 50, 2.0, 1.0, 2.0, 0.1);
                    level.sendParticles(ParticleTypes.CLOUD, at.x, at.y + 1, at.z, 30, 2.0, 1.0, 2.0, 0.05);
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.6F, 0.6F);
                    area(level, player, at, 4.0, e -> hurt(level, player, e, damage * 0.8F));
                }
                case VENOM_THORNS -> {
                    level.sendParticles(ParticleTypes.COMPOSTER, at.x, at.y + 0.3, at.z, 50, 3.0, 0.2, 3.0, 0);
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.SWEET_BERRY_BUSH_PLACE, SoundSource.PLAYERS, 1.5F, 0.8F);
                    area(level, player, at, 5.0, e -> {
                        hurt(level, player, e, damage * 0.3F);
                        e.addEffect(new MobEffectInstance(MobEffects.POISON, 120, 2));
                        e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 80, 3));
                    });
                }
                case BLADE_RAIN -> {
                    for (int i = 0; i < 6; i++) {
                        double ang = i * Math.PI / 3;
                        Vec3 p = at.add(Math.cos(ang) * 2.5, 0, Math.sin(ang) * 2.5);
                        Fx3D.lance(level, p.add(0, 14, 0), p, "minecraft:iron_sword");
                    }
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 1.2F, 1.4F);
                    area(level, player, at, 4.5, e -> hurt(level, player, e, damage * 0.6F));
                }
                case SHOUT -> {
                    Fx3D.ring(level, at.add(0, 1, 0), 6.0, 20, 12);
                    level.sendParticles(ParticleTypes.NOTE, at.x, at.y + 1, at.z, 20, 3.0, 1.0, 3.0, 1);
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.WARDEN_ROAR, SoundSource.PLAYERS, 1.2F, 1.4F);
                    area(level, player, at, 6.0, e -> {
                        hurt(level, player, e, damage * 0.3F);
                        Vec3 push = e.position().subtract(at).multiply(1, 0, 1).normalize().scale(2.2);
                        e.push(push.x, 0.6, push.z);
                        e.hurtMarked = true;
                    });
                }
                case STASIS -> {
                    level.sendParticles(ParticleTypes.ENCHANT, at.x, at.y + 1, at.z, 80, 3.0, 1.5, 3.0, 1.0);
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 1.5F, 0.5F);
                    area(level, player, at, 5.0, e -> {
                        e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 80, 9));
                        e.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 80, 2));
                        e.addEffect(new MobEffectInstance(MobEffects.GLOWING, 80, 0));
                        e.setDeltaMovement(Vec3.ZERO);
                        e.hurtMarked = true;
                    });
                }
                case PLASMA -> {
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y + 1, at.z, 60, 2.0, 1.0, 2.0, 0.3);
                    level.sendParticles(ModParticles.LIGHT_SHARD.value(), at.x, at.y + 1, at.z, 30, 2.0, 1.0, 2.0, 0.1);
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS, 1.4F, 1.2F);
                    area(level, player, at, 5.0, e -> {
                        hurt(level, player, e, damage * 0.5F);
                        e.igniteForSeconds(3.0F);
                    });
                }
                default -> {}
            }
        }
    }

    private static void area(ServerLevel level, ServerPlayer player, Vec3 at, double radius, java.util.function.Consumer<LivingEntity> action) {
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(radius),
                e -> e != player && e.isAlive() && !SlimeSkills.isFriend(e, player) && e.position().distanceTo(at) <= radius)) {
            action.accept(e);
        }
    }

    private static void hurt(ServerLevel level, ServerPlayer player, LivingEntity e, float damage) {
        e.invulnerableTime = 0;
        e.hurtServer(level, level.damageSources().indirectMagic(player, player), damage);
    }

    // ================================================================ partículas

    public static ParticleOptions particle(Element el) {
        return switch (el) {
            case FIRE -> ParticleTypes.FLAME;
            case WATER -> ParticleTypes.SPLASH;
            case EARTH -> new DustParticleOptions(0x7A5230, 1.3F);
            case WIND -> ParticleTypes.CLOUD;
            case LIGHTNING -> ParticleTypes.ELECTRIC_SPARK;
            case SHADOW -> ModParticles.SHADOW_SMOKE.value();
            case LIGHT -> ParticleTypes.END_ROD;
            case SLIME -> ParticleTypes.ITEM_SLIME;
            case POISON -> new DustParticleOptions(0x6ACB2A, 1.1F);
            case WITHER -> ParticleTypes.LARGE_SMOKE;
            case VOID -> ParticleTypes.REVERSE_PORTAL;
            case GRAVITY -> new DustParticleOptions(0xC050C0, 1.2F);
            case AETHER -> ModParticles.LIGHT_SHARD.value();
            case ICE -> ParticleTypes.SNOWFLAKE;
            case NATURE -> ParticleTypes.COMPOSTER;
            case METAL -> new DustParticleOptions(0xB8C0C8, 1.1F);
            case SOUND -> ParticleTypes.NOTE;
            case TIME -> ParticleTypes.ENCHANT;
            case CHAOS -> ParticleTypes.WITCH;
        };
    }
}
