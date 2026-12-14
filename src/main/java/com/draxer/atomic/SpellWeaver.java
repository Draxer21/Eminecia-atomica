package com.draxer.atomic;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Motor de tejido de hechizos: junta 2, 3, 4... hechizos en uno nuevo.
 *
 * <p>Cada hechizo aporta un papel:
 * <ul>
 *   <li><b>Forma</b> (la primera que aparezca manda): Proyección → haz, Lanza de sangre → lanza,
 *   Paso sombra → embestida, Plataforma de slime → zona, Contraataque → égida. Sin forma: estallido.</li>
 *   <li><b>Runas</b> (todo lo demás, se apilan): Sobrecarga = más potencia (cuesta vida), Despertar =
 *   alcance, Sigilo = emboscada, Modo Shadow = se multiplica, Detección = busca al enemigo, Armadura =
 *   empuje, Drenaje = roba vida, Vuelo = cae del cielo, Ocultamiento = silencioso y más barato, Forja =
 *   dura más, Murciélago = enjambre, Convocatoria = eco (se repite)... Una segunda forma también es runa.</li>
 *   <li><b>Esencia</b>: la escuela de cada pieza (sombra ciega, slime ralentiza, maná perfora, sangre marchita).</li>
 * </ul>
 *
 * <p>Cuántas piezas aguantas depende de la maestría más baja de las que uses. Si te pasas o tu maestría
 * es baja, el tejido puede desgarrarse: explota, te quema el poder o se vuelve contra ti.
 */
@EventBusSubscriber(modid = DraxAtomic.MOD_ID)
public final class SpellWeaver {
    private SpellWeaver() {}

    public static final int SLOTS = 6;
    public static final int MAX_PARTS = 6;
    public static final int MAX_STABILITY = 5;
    /** En los paquetes, las piezas elementales van como 100 + índice del elemento. */
    public static final int ELEMENT_OFFSET = 100;

    public enum Form { BEAM, LANCE, DASH, ZONE, WARD, NOVA }

    // ================================================================ reglas (también las usa el cliente)

    public static Form formOf(MagicState.Spell spell) {
        return switch (spell) {
            case PROJECTION -> Form.BEAM;
            case BLOOD_LANCE -> Form.LANCE;
            case SHADOW_STEP -> Form.DASH;
            case SLIME_PLATFORM -> Form.ZONE;
            case COUNTER -> Form.WARD;
            default -> null;
        };
    }

    /** La pieza que da la forma (la primera con forma), o null si es un estallido. */
    public static MagicState.Spell formPart(List<MagicState.Spell> parts) {
        for (MagicState.Spell p : parts) if (formOf(p) != null) return p;
        return null;
    }

    public static Form form(List<MagicState.Spell> parts) {
        MagicState.Spell p = formPart(parts);
        return p == null ? Form.NOVA : formOf(p);
    }

    /** Las runas: todas las piezas menos la que da la forma. */
    public static List<MagicState.Spell> runes(List<MagicState.Spell> parts) {
        List<MagicState.Spell> list = new ArrayList<>(parts);
        list.remove(formPart(parts));
        return list;
    }

    /** Piezas que aguantas sin riesgo según la maestría más baja de las piezas. */
    public static int capacity(int minMastery) {
        if (minMastery < Mastery.COMBO_LEVEL) return 1;
        if (minMastery < 5) return 2;
        if (minMastery < 7) return 3;
        if (minMastery < 9) return 4;
        if (minMastery < 10) return 5;
        return 6;
    }

    /** Probabilidad de que el tejido salga bien. */
    public static float chance(int parts, int minMastery, int stability) {
        if (parts <= 1) return 1.0F;
        int cap = capacity(minMastery);
        float c = parts <= cap ? 0.95F : 0.95F - 0.25F * (parts - cap);
        if (minMastery < Mastery.COMBO_LEVEL) c = Math.min(c, 0.45F - 0.1F * (Mastery.COMBO_LEVEL - minMastery));
        c += 0.04F * Math.min(stability, MAX_STABILITY);
        return Math.max(0.05F, Math.min(0.99F, c));
    }

    public static float costMultiplier(int parts) {
        return 1.0F + 0.15F * Math.max(0, parts - 2);
    }

    /** Lo que cuesta cada pieza al tejerla (los sostenidos cuentan como mínimo 15). */
    public static int baseCost(MagicState.Spell spell) {
        return Math.max(spell.cost(), 15);
    }

    /** Nombre del tejido: "Haz de Sobrecarga, Multiplicidad y Sed". */
    public static MutableComponent name(List<MagicState.Spell> parts) {
        return name(parts, List.of());
    }

    /** Con elementos: "Haz de Fuego, Viento y Sobrecarga". */
    public static MutableComponent name(List<MagicState.Spell> parts, List<Element> elements) {
        if (ManaTorrent.matches(parts, elements)) return Component.translatable("weave.draxatomic.torrent");
        if (parts.isEmpty() && elements.isEmpty()) return Component.translatable("weave.draxatomic.empty");
        MutableComponent form = Component.translatable("weave.draxatomic.form." + form(parts).name().toLowerCase());
        List<MutableComponent> words = new ArrayList<>();
        for (Element e : elements) words.add(Component.translatable("element.draxatomic." + e.id()));
        for (MagicState.Spell r : runes(parts)) words.add(rune(r));
        if (words.isEmpty()) return form;
        MutableComponent list = words.get(0);
        for (int i = 1; i < words.size(); i++) {
            list = i == words.size() - 1
                    ? Component.translatable("weave.draxatomic.and", list, words.get(i))
                    : list.append(Component.literal(", ")).append(words.get(i));
        }
        return Component.translatable("weave.draxatomic.name", form, list);
    }

    private static MutableComponent rune(MagicState.Spell spell) {
        return Component.translatable("weave.draxatomic.rune." + spell.id());
    }

    // ================================================================ lanzar

    /** Perfil de un tejido: qué hace cada runa, ya sumado. */
    static final class Profile {
        Form form;
        List<MagicState.Spell> parts;
        Set<MagicState.Spell> runes = EnumSet.noneOf(MagicState.Spell.class);
        Set<MagicState.School> essence = EnumSet.noneOf(MagicState.School.class);
        Set<Element> elements = EnumSet.noneOf(Element.class);
        List<ElementalMagic.Reaction> reactions = List.of();
        float damage;
        int count = 1;
        float range = 1;
        float lifesteal;
        float persist = 1;
        boolean homing;
        boolean sky;
        boolean echo;

        boolean has(MagicState.Spell spell) {
            return runes.contains(spell);
        }
    }

    static Profile profile(ServerPlayer player, List<MagicState.Spell> parts, List<Element> elements, float compression) {
        Profile p = new Profile();
        p.parts = parts;
        p.form = form(parts);
        p.runes.addAll(runes(parts));
        for (MagicState.Spell s : parts) p.essence.add(s.school());
        p.elements.addAll(elements);
        p.reactions = ElementalMagic.reactions(p.elements);
        float mastery = 0;
        for (MagicState.Spell s : parts) mastery += Mastery.powerFactor(player, s);
        for (Element e : elements) mastery += Mastery.powerFactor(Mastery.level(player, e));
        int pieces = parts.size() + elements.size();
        mastery /= Math.max(1, pieces);
        p.damage = 10.0F * Magic.power(player) * mastery * compression * (1.0F + 0.3F * (pieces - 1));
        p.damage *= 1.0F + 0.15F * elements.size();
        Element affinity = Magic.state(player).affinityElement();
        if (affinity != null && p.elements.contains(affinity)) p.damage *= 1.25F;
        p.damage *= ManaWorld.weaveFactor(player, p.elements);
        if (p.has(MagicState.Spell.OVERLOAD)) p.damage *= 1.8F;
        if (p.has(MagicState.Spell.AWAKENING)) {
            p.damage *= 1.2F;
            p.range *= 1.5F;
        }
        if (p.has(MagicState.Spell.PROJECTION)) p.damage *= 1.25F;
        if (p.form == Form.LANCE) p.damage *= 1.3F;
        if (p.has(MagicState.Spell.SHADOW_MODE)) p.count += 2;
        if (p.has(MagicState.Spell.BAT_FORM)) {
            p.count += 1;
            p.lifesteal += 0.1F;
        }
        if (p.has(MagicState.Spell.BLOOD_DRAIN)) p.lifesteal += 0.25F;
        if (p.has(MagicState.Spell.SLIME_FORGE)) p.persist = 1.5F;
        p.homing = p.has(MagicState.Spell.MANA_SENSE);
        p.sky = p.has(MagicState.Spell.FLIGHT);
        p.echo = p.has(MagicState.Spell.SUMMON_GARDEN);
        return p;
    }

    /** Costo real de un tejido para este jugador. */
    static int cost(ServerPlayer player, List<MagicState.Spell> parts, List<Element> elements) {
        if (ManaTorrent.matches(parts, elements)) return Mana.get(player);
        if (player.isCreative()) return 0;
        MagicState state = Magic.state(player);
        return cost(parts, elements, state.level(MagicState.Upgrade.EFFICIENCY), state.on(MagicState.Spell.AWAKENING),
                spell -> Mastery.level(player, spell), element -> Mastery.level(player, element));
    }

    static int cost(List<MagicState.Spell> parts, List<Element> elements, int efficiencyLevel, boolean awakened,
                    ToIntFunction<MagicState.Spell> spellMastery, ToIntFunction<Element> elementMastery) {
        float total = 0;
        for (MagicState.Spell s : parts) {
            total += Magic.cost(baseCost(s), efficiencyLevel, awakened) * Mastery.costFactor(spellMastery.applyAsInt(s));
        }
        for (Element e : elements) {
            total += Magic.cost(e.cost(), efficiencyLevel, awakened) * Mastery.costFactor(elementMastery.applyAsInt(e));
        }
        if (parts.contains(MagicState.Spell.CONCEAL)) total *= 0.9F;
        return Math.max(1, Math.round(total * costMultiplier(parts.size() + elements.size())));
    }

    static int minMastery(ServerPlayer player, List<MagicState.Spell> parts, List<Element> elements) {
        int min = Mastery.MAX_LEVEL;
        for (MagicState.Spell s : parts) min = Math.min(min, Mastery.level(player, s));
        for (Element e : elements) min = Math.min(min, Mastery.level(player, e));
        return player.isCreative() ? Mastery.MAX_LEVEL : min;
    }

    /** Lanza el hechizo tejido de un espacio. */
    static void cast(ServerPlayer player, int slot) {
        ServerLevel level = (ServerLevel) player.level();
        List<MagicState.Spell> parts = Magic.state(player).woven(slot);
        List<Element> elements = Magic.state(player).wovenElements(slot);
        int pieces = parts.size() + elements.size();
        if (pieces < 2) {
            player.sendOverlayMessage(Component.translatable("message.draxatomic.weave_empty").withStyle(ChatFormatting.GRAY));
            return;
        }
        for (MagicState.Spell s : parts) {
            if (!Magic.knows(player, s) || s.blood() && !Vampires.knowsBloodMagic(player) && !player.isCreative()) {
                player.sendOverlayMessage(Component.translatable("message.draxatomic.weave_unknown",
                        Component.translatable("spell.draxatomic." + s.id())).withStyle(ChatFormatting.GRAY));
                return;
            }
        }
        for (Element e : elements) {
            if (!Magic.state(player).knows(e) && !player.isCreative()) {
                player.sendOverlayMessage(Component.translatable("message.draxatomic.weave_unknown",
                        Component.translatable("element.draxatomic." + e.id())).withStyle(ChatFormatting.GRAY));
                return;
            }
        }
        Component why = MageBody.blocked(player, null);
        for (Element e : elements) if (why == null) why = MageBody.blocked(player, e);
        if (why != null) {
            player.sendOverlayMessage(why);
            return;
        }
        if (ManaTorrent.matches(parts, elements)) {
            if (ManaTorrent.start(level, player)) {
                Progression.dailyProgress(player, Progression.Daily.CAST, 1);
                Achievements.grant(player, "first_combo");
            }
            return;
        }
        int cost = cost(player, parts, elements);
        if (!Mana.spend(player, cost)) {
            player.sendOverlayMessage(Component.translatable("message.draxatomic.no_power", cost).withStyle(ChatFormatting.RED));
            return;
        }
        Progression.dailyProgress(player, Progression.Daily.CAST, 1);
        float chance = chance(pieces, minMastery(player, parts, elements), Magic.state(player).stability());
        if (player.getRandom().nextFloat() > chance) {
            backlash(level, player, parts, elements);
            for (MagicState.Spell s : parts) Mastery.gain(player, s, 1, null);
            for (Element e : elements) Mastery.gain(player, e, 1, null);
            return;
        }
        Profile p = profile(player, parts, elements, Magic.consumeCompression(player));
        MutableComponent shown = name(parts, elements);
        for (ElementalMagic.Reaction r : p.reactions) {
            shown = shown.append(Component.literal(" ⚡ ")).append(Component.translatable("reaction.draxatomic." + r.id()).withStyle(ChatFormatting.GOLD));
        }
        player.sendOverlayMessage(shown.withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
        if (p.has(MagicState.Spell.OVERLOAD)) {
            float hp = Math.min(2.0F + pieces, player.getHealth() - 2.0F);
            if (hp > 0) player.hurtServer(level, level.damageSources().magic(), hp);
        }
        if (!p.has(MagicState.Spell.CONCEAL)) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.EVOKER_CAST_SPELL, SoundSource.PLAYERS, 0.9F, 1.4F - pieces * 0.08F);
        }
        if (!p.has(MagicState.Spell.CONCEAL)) {
            List<Integer> colors = new java.util.ArrayList<>();
            for (Element e : elements) colors.add(e.color());
            for (MagicState.Spell s : parts) colors.add(s.school().color());
            MagicCircle.weave(level, player, colors, pieces);
        }
        unleash(level, player, p);
        if (p.echo) schedule(level, player, 20, () -> {
            p.echo = false;
            p.damage *= 0.6F;
            unleash(level, player, p);
        });
        Achievements.grant(player, "first_combo");
        if (!p.reactions.isEmpty()) Achievements.grant(player, "first_reaction");
        fusions(player, elements);
        for (MagicState.Spell s : parts) Mastery.gain(player, s, 3, null);
        for (Element e : elements) Mastery.gain(player, e, 3, null);
    }

    private static void unleash(ServerLevel level, ServerPlayer player, Profile p) {
        if (p.has(MagicState.Spell.SHADOW_STEALTH)) player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 60, 0, false, false));
        if (p.has(MagicState.Spell.COUNTER)) player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 60, 0, false, false));
        if (p.has(MagicState.Spell.FLIGHT) && p.form == Form.DASH) player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 60, 0, false, false));
        switch (p.form) {
            case BEAM, LANCE -> beams(level, player, p);
            case DASH -> dash(level, player, p);
            case NOVA -> nova(level, player, p, player.position(), 5.0F * p.range + 2.0F * (p.count - 1));
            case ZONE -> zone(level, player, p);
            case WARD -> ward(level, player, p);
        }
    }

    // ---------------------------------------------------------------- formas

    private static void beams(ServerLevel level, ServerPlayer player, Profile p) {
        double range = 32 * Magic.reach(player) * p.range;
        Vec3 eye = player.getEyePosition().add(0, -0.2, 0);
        List<LivingEntity> targets = p.homing ? nearest(level, player, range, p.count) : List.of();
        for (int i = 0; i < p.count; i++) {
            Vec3 dir;
            if (i < targets.size()) dir = targets.get(i).getBoundingBox().getCenter().subtract(eye).normalize();
            else {
                float spread = (i - (p.count - 1) / 2.0F) * 10.0F;
                dir = Vec3.directionFromRotation(player.getXRot(), player.getYRot() + spread);
            }
            Vec3 from = eye;
            Vec3 to = clip(level, player, from, from.add(dir.scale(range)));
            if (p.sky) {
                // Cae del cielo sobre el punto al que apuntabas.
                from = to.add(0, 14, 0);
                to = clip(level, player, from, to.add(0, -1, 0));
            }
            float width = p.form == Form.LANCE ? 0.6F : 0.9F + 0.1F * (p.parts.size() + p.elements.size());
            Fx3D.lance(level, from.add(to.subtract(from).normalize().scale(1.2)), to, glass(p));
            trail(level, p, from, to);
            for (LivingEntity e : along(level, player, from, to, width)) strike(level, player, p, e, p.damage / (p.count > 1 ? 1.4F : 1.0F));
            impact(level, player, p, to, i == 0);
        }
    }

    private static void dash(ServerLevel level, ServerPlayer player, Profile p) {
        List<LivingEntity> targets = p.homing || p.has(MagicState.Spell.SHADOW_STEALTH) ? nearest(level, player, 24 * p.range, p.count) : List.of();
        for (int i = 0; i < p.count; i++) {
            Vec3 from = player.position();
            Vec3 to;
            if (i < targets.size()) {
                LivingEntity t = targets.get(i);
                Vec3 back = t.getLookAngle().multiply(1, 0, 1);
                if (back.lengthSqr() < 1.0E-4) back = t.position().subtract(from).multiply(1, 0, 1);
                to = t.position().subtract(back.normalize().scale(1.2 + t.getBbWidth() / 2));
                BlockPos at = BlockPos.containing(to);
                if (!level.getBlockState(at).isAir() || !level.getBlockState(at.above()).isAir()) to = t.position();
            } else {
                Vec3 look = player.getLookAngle();
                Vec3 eye = player.getEyePosition();
                Vec3 end = clip(level, player, eye, eye.add(look.scale(10 * p.range * Magic.reach(player))));
                to = end.subtract(look.scale(0.6)).add(0, -player.getEyeHeight(), 0);
            }
            trail(level, p, from.add(0, 1, 0), to.add(0, 1, 0));
            for (LivingEntity e : along(level, player, from.add(0, 1, 0), to.add(0, 1, 0), 1.3F)) strike(level, player, p, e, p.damage);
            if (i < targets.size()) strike(level, player, p, targets.get(i), p.damage * 0.5F);
            player.teleportTo(to.x, to.y, to.z);
            player.fallDistance = 0;
            impact(level, player, p, to, i == 0);
        }
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.7F, 1.5F);
    }

    private static void nova(ServerLevel level, ServerPlayer player, Profile p, Vec3 center, double radius) {
        level.sendParticles(ModParticles.SHOCKWAVE.value(), center.x, center.y + 0.5, center.z, 1, 0, 0, 0, 0);
        Fx3D.ring(level, center.add(0, 0.4, 0), radius, 18, 14);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(center, center).inflate(radius),
                e -> e != player && e.isAlive() && !SlimeSkills.isFriend(e, player) && e.position().distanceTo(center) <= radius)) {
            if (p.sky) {
                Vec3 c = e.getBoundingBox().getCenter();
                Fx3D.lance(level, c.add(0, 12, 0), c, glass(p));
            }
            strike(level, player, p, e, p.damage);
        }
        burst(level, p, center.add(0, 1, 0), (int) (20 * radius));
        impact(level, player, p, center, true);
    }

    private record Zone(ServerLevel level, UUID owner, Vec3 center, Profile profile, int[] ticks) {}

    private static final List<Zone> ZONES = new ArrayList<>();

    private static void zone(ServerLevel level, ServerPlayer player, Profile p) {
        Vec3 eye = player.getEyePosition();
        Vec3 at = clip(level, player, eye, eye.add(player.getLookAngle().scale(24 * p.range)));
        ZONES.add(new Zone(level, player.getUUID(), at, p, new int[] {(int) (100 * p.persist)}));
        Fx3D.ring(level, at.add(0, 0.2, 0), 3.5 + p.count, 20, (int) (100 * p.persist));
        level.playSound(null, at.x, at.y, at.z, SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 1.2F, 0.7F);
    }

    private record Ward(Profile profile, long until) {}

    private static final Map<UUID, Ward> WARDS = new HashMap<>();

    private static void ward(ServerLevel level, ServerPlayer player, Profile p) {
        WARDS.put(player.getUUID(), new Ward(p, level.getGameTime() + (long) (100 * p.persist)));
        player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, (int) (100 * p.persist), Math.min(4, p.parts.size() + p.elements.size() - 1), false, false));
        Fx3D.ring(level, player.position().add(0, 1.0, 0), 1.6, 12, 20);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SHIELD_BLOCK.value(), SoundSource.PLAYERS, 1.0F, 0.8F);
    }

    /** La égida devuelve el primer golpe: daña al atacante y estalla alrededor. */
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) return;
        Ward w = WARDS.get(player.getUUID());
        if (w == null) return;
        if (level.getGameTime() > w.until()) {
            WARDS.remove(player.getUUID());
            return;
        }
        if (!(event.getSource().getEntity() instanceof LivingEntity attacker) || attacker == player) return;
        WARDS.remove(player.getUUID());
        event.setCanceled(true);
        strike(level, player, w.profile(), attacker, w.profile().damage + event.getAmount() * 2.0F);
        nova(level, player, w.profile(), player.position(), 3.0 + w.profile().count);
    }

    // ---------------------------------------------------------------- golpes

    private static void strike(ServerLevel level, ServerPlayer player, Profile p, LivingEntity e, float damage) {
        if (e == player || SlimeSkills.isFriend(e, player)) return;
        if (p.essence.contains(MagicState.School.MANA)) damage *= 1.15F;
        if (p.has(MagicState.Spell.SHADOW_STEALTH) && e instanceof Mob mob && mob.getTarget() != player) damage *= 1.5F;
        if (!p.elements.isEmpty()) {
            // Debilidades y resistencias elementales.
            float f = ElementalMagic.factor(e, p.elements);
            if (f >= 1.5F) level.sendParticles(ParticleTypes.CRIT, e.getX(), e.getY() + e.getBbHeight(), e.getZ(), 12, 0.3, 0.3, 0.3, 0.2);
            else if (f <= 0.5F) level.sendParticles(ParticleTypes.SMOKE, e.getX(), e.getY() + e.getBbHeight(), e.getZ(), 6, 0.2, 0.2, 0.2, 0.01);
            damage *= f;
        }
        e.invulnerableTime = 0;
        if (damage <= 0 || !e.hurtServer(level, level.damageSources().indirectMagic(player, player), damage)) return;
        if (!p.elements.isEmpty()) ElementalMagic.onHit(level, player, e, p.elements, damage, p.persist);
        int t = (int) (60 * p.persist);
        if (p.essence.contains(MagicState.School.SHADOW)) e.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, t / 2, 0));
        if (p.essence.contains(MagicState.School.SLIME)) e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, t, 1));
        if (p.essence.contains(MagicState.School.BLOOD)) e.addEffect(new MobEffectInstance(MobEffects.WITHER, t, p.has(MagicState.Spell.BLOOD_LANCE) ? 1 : 0));
        if (p.homing) e.addEffect(new MobEffectInstance(MobEffects.GLOWING, 100, 0));
        if (p.has(MagicState.Spell.SLIME_ARMOR)) {
            Vec3 push = e.position().subtract(player.position()).multiply(1, 0, 1).normalize().scale(1.2);
            e.push(push.x, 0.4, push.z);
            e.hurtMarked = true;
        }
        if (p.lifesteal > 0) player.heal(Math.min(4.0F, damage * p.lifesteal));
        if (e instanceof Enemy) {
            for (MagicState.Spell s : p.parts) Mastery.gain(player, s, 1, e);
            for (Element el : p.elements) Mastery.gain(player, el, 1, e);
        }
    }

    /** Al llegar: Sobrecarga estalla, Plataforma deja un pantano, Paso sombra te lleva. */
    private static void impact(ServerLevel level, ServerPlayer player, Profile p, Vec3 at, boolean first) {
        if (first && !p.reactions.isEmpty()) ElementalMagic.onImpact(level, player, at, p.reactions, p.damage);
        if (first && !p.elements.isEmpty()) ElementalTerrain.weave(level, player, at, p.elements);
        if (p.has(MagicState.Spell.OVERLOAD)) {
            level.sendParticles(ModParticles.SHOCKWAVE.value(), at.x, at.y + 0.5, at.z, 1, 0, 0, 0, 0);
            level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.8F, 1.3F);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(3), e -> e != player)) {
                strike(level, player, p, e, p.damage * 0.4F);
            }
        }
        if (p.has(MagicState.Spell.SLIME_PLATFORM) && p.form != Form.ZONE) {
            Profile field = new Profile();
            field.parts = p.parts;
            field.essence.add(MagicState.School.SLIME);
            field.damage = 0;
            ZONES.add(new Zone(level, player.getUUID(), at, field, new int[] {(int) (80 * p.persist)}));
            level.sendParticles(ParticleTypes.ITEM_SLIME, at.x, at.y + 0.3, at.z, 30, 1.5, 0.1, 1.5, 0);
        }
        if (first && p.has(MagicState.Spell.SHADOW_STEP) && p.form != Form.DASH) {
            player.teleportTo(at.x, at.y, at.z);
            player.fallDistance = 0;
        }
    }

    // ---------------------------------------------------------------- desgarro

    /** El tejido falla: explota, quema el poder o se vuelve contra ti. Más piezas, peor. */
    private static void backlash(ServerLevel level, ServerPlayer player, List<MagicState.Spell> parts, List<Element> elements) {
        int n = parts.size() + elements.size();
        int roll = player.getRandom().nextInt(6 + n);
        Vec3 c = player.position().add(0, 1, 0);
        if (roll < 2 + n) {
            // Explosión.
            level.sendParticles(ModParticles.SHOCKWAVE.value(), true, true, c.x, c.y, c.z, 2, 0.4, 0.4, 0.4, 0);
            Fx3D.shards(level, c, 4 + n, 2.5, 18);
            level.playSound(null, c.x, c.y, c.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.2F, 0.8F);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(3), LivingEntity::isAlive)) {
                e.hurtServer(level, level.damageSources().magic(), e == player ? 3.0F + 2.0F * n : 2.0F + n);
                Vec3 push = e == player ? player.getLookAngle().scale(-1.2) : e.position().subtract(c).normalize().scale(1.0);
                e.push(push.x, 0.5, push.z);
                e.hurtMarked = true;
            }
            message(player, "message.draxatomic.weave_explodes");
        } else if (roll < 4 + n) {
            // Quemadura de poder.
            Mana.steal(player, Mana.get(player));
            Mana.sync(player);
            player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 200, 1));
            player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 200, 0));
            level.sendParticles(ModParticles.ENERGY_PETAL.value(), c.x, c.y, c.z, 50, 0.5, 0.8, 0.5, 0.1);
            message(player, "message.draxatomic.weave_burns");
        } else if (roll < 5 + n) {
            // Se vuelve contra ti.
            for (MagicState.Spell s : parts) {
                switch (s.school()) {
                    case SHADOW -> player.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 120, 0));
                    case SLIME -> player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 120, 2));
                    case BLOOD -> player.addEffect(new MobEffectInstance(MobEffects.WITHER, 100, 1));
                    case MANA -> player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 160, 0));
                }
            }
            for (Element el : elements) {
                switch (el) {
                    case FIRE -> player.igniteForSeconds(4.0F);
                    case POISON -> player.addEffect(new MobEffectInstance(MobEffects.POISON, 120, 1));
                    case WITHER -> player.addEffect(new MobEffectInstance(MobEffects.WITHER, 100, 1));
                    case GRAVITY, EARTH -> player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 120, 3));
                    case AETHER -> {
                        Mana.steal(player, Mana.get(player) / 2);
                        Mana.sync(player);
                    }
                    case WIND -> player.push(0, 1.2, 0);
                    default -> player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 160, 0));
                }
            }
            player.hurtMarked = true;
            player.hurtServer(level, level.damageSources().magic(), 2.0F * n);
            message(player, "message.draxatomic.weave_inverts");
        } else {
            level.sendParticles(ParticleTypes.SMOKE, c.x, c.y, c.z, 30, 0.4, 0.6, 0.4, 0.02);
            level.playSound(null, c.x, c.y, c.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.8F, 1.2F);
            message(player, "message.draxatomic.weave_fizzles");
        }
    }

    private static void message(ServerPlayer player, String key) {
        player.sendSystemMessage(Component.translatable(key).withStyle(ChatFormatting.RED));
    }

    // ---------------------------------------------------------------- ayudas

    private static Vec3 clip(ServerLevel level, ServerPlayer player, Vec3 from, Vec3 to) {
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.MISS ? to : hit.getLocation();
    }

    private static List<LivingEntity> along(ServerLevel level, ServerPlayer player, Vec3 from, Vec3 to, float width) {
        Vec3 seg = to.subtract(from);
        double len2 = Math.max(1.0E-4, seg.lengthSqr());
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(from, to).inflate(width + 1), e -> e != player && e.isAlive())) {
            Vec3 c = e.getBoundingBox().getCenter();
            double t = Math.max(0, Math.min(1, c.subtract(from).dot(seg) / len2));
            if (c.distanceTo(from.add(seg.scale(t))) <= width + e.getBbWidth() / 2) out.add(e);
        }
        return out;
    }

    private static List<LivingEntity> nearest(ServerLevel level, ServerPlayer player, double range, int count) {
        List<LivingEntity> list = new ArrayList<>(level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(range),
                e -> e.isAlive() && e instanceof Enemy && !SlimeSkills.isFriend(e, player) && player.hasLineOfSight(e)));
        list.sort((a, b) -> Double.compare(a.distanceToSqr(player), b.distanceToSqr(player)));
        return list.subList(0, Math.min(count, list.size()));
    }

    private static String glass(Profile p) {
        if (!p.elements.isEmpty()) return p.elements.iterator().next().glass();
        MagicState.Spell part = formPart(p.parts);
        MagicState.School school = part != null ? part.school() : p.parts.get(0).school();
        return switch (school) {
            case SHADOW -> "minecraft:black_stained_glass";
            case SLIME -> "minecraft:lime_stained_glass";
            case MANA -> "minecraft:light_blue_stained_glass";
            case BLOOD -> "minecraft:red_stained_glass";
        };
    }

    private static ParticleOptions particle(MagicState.School school) {
        return switch (school) {
            case SHADOW -> ModParticles.SHADOW_SMOKE.value();
            case SLIME -> ParticleTypes.ITEM_SLIME;
            case MANA -> ModParticles.VIOLET_SPARK.value();
            case BLOOD -> ModParticles.BLOOD_DROP.value();
        };
    }

    private static void trail(ServerLevel level, Profile p, Vec3 from, Vec3 to) {
        Vec3 seg = to.subtract(from);
        int steps = Math.max(4, (int) (seg.length() * 1.5));
        List<ParticleOptions> kinds = new ArrayList<>();
        for (Element e : p.elements) kinds.add(ElementalMagic.particle(e));
        for (MagicState.School s : p.essence) kinds.add(particle(s));
        if (kinds.isEmpty()) kinds.add(ModParticles.VIOLET_SPARK.value());
        for (int i = 0; i < steps; i++) {
            Vec3 at = from.add(seg.scale(i / (double) steps));
            level.sendParticles(kinds.get(i % kinds.size()), at.x, at.y, at.z, 1, 0.08, 0.08, 0.08, 0);
        }
    }

    private static void burst(ServerLevel level, Profile p, Vec3 at, int count) {
        for (Element e : p.elements) {
            level.sendParticles(ElementalMagic.particle(e), at.x, at.y, at.z, Math.min(80, count / 2), 1.5, 0.6, 1.5, 0.05);
        }
        if (p.essence.isEmpty()) return;
        for (MagicState.School s : p.essence) {
            level.sendParticles(particle(s), at.x, at.y, at.z, Math.min(120, count / p.essence.size()), 1.5, 0.6, 1.5, 0.05);
        }
    }

    // ---------------------------------------------------------------- tiempo

    private record Task(ServerLevel level, ServerPlayer owner, int[] delay, Runnable run) {}

    private static final List<Task> TASKS = new ArrayList<>();

    private static void schedule(ServerLevel level, ServerPlayer owner, int ticks, Runnable run) {
        TASKS.add(new Task(level, owner, new int[] {ticks}, run));
    }

    private static ServerPlayer activeOwner(ServerLevel level, UUID id) {
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(id);
        return owner != null && owner.level() == level && owner.isAlive() && !owner.isSpectator() ? owner : null;
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!TASKS.isEmpty()) {
            List<Task> due = new ArrayList<>();
            TASKS.removeIf(t -> {
                if (activeOwner(t.level(), t.owner().getUUID()) != t.owner()) return true;
                if (--t.delay()[0] > 0) return false;
                due.add(t);
                return true;
            });
            for (Task t : due) {
                if (activeOwner(t.level(), t.owner().getUUID()) == t.owner()) t.run().run();
            }
        }
        Iterator<Zone> it = ZONES.iterator();
        while (it.hasNext()) {
            Zone z = it.next();
            ServerLevel level = z.level();
            ServerPlayer owner = activeOwner(level, z.owner());
            if (--z.ticks()[0] <= 0 || owner == null) {
                it.remove();
                continue;
            }
            if (z.ticks()[0] % 10 != 0) continue;
            Vec3 c = z.center();
            double r = 3.5 + (z.profile().count - 1);
            for (MagicState.School s : z.profile().essence) {
                level.sendParticles(particle(s), c.x, c.y + 0.2, c.z, 8, r * 0.5, 0.05, r * 0.5, 0.01);
            }
            if (z.ticks()[0] % 20 != 0) continue;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(r, 2, r),
                    e -> e.isAlive() && e.position().distanceTo(c) <= r && e != owner)) {
                if (z.ticks()[0] <= 0 || activeOwner(level, z.owner()) != owner) break;
                if (SlimeSkills.isFriend(e, owner)) continue;
                e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 2));
                if (z.profile().damage > 0) strike(level, owner, z.profile(), e, z.profile().damage * 0.35F);
            }
        }
    }

    static void forget(UUID player) {
        cancelWorldEffects(player);
        WARDS.remove(player);
        HINTED.removeIf(k -> k.startsWith(player + "/"));
    }

    static void cancelWorldEffects(UUID player) {
        for (Zone zone : ZONES) {
            if (zone.owner().equals(player)) zone.ticks()[0] = 0;
        }
        TASKS.removeIf(task -> task.owner().getUUID().equals(player));
    }

    static void clearTransientEffects() {
        ZONES.clear();
        TASKS.clear();
        WARDS.clear();
        HINTED.clear();
    }

    private static final java.util.Set<String> HINTED = new java.util.HashSet<>();

    /** Fusión elemental: tejer juntos los dos elementos de una fusión, con maestría 5 en ambos, la descubre. */
    private static void fusions(ServerPlayer player, List<Element> elements) {
        for (Element f : Element.values()) {
            if (!f.fused() || !elements.contains(f.fusionA()) || !elements.contains(f.fusionB())) continue;
            MagicState st = Magic.state(player);
            if (st.knows(f)) continue;
            boolean ready = player.isCreative() || Mastery.level(player, f.fusionA()) >= Element.FUSION_LEVEL
                    && Mastery.level(player, f.fusionB()) >= Element.FUSION_LEVEL;
            Component a = Component.translatable("element.draxatomic." + f.fusionA().id());
            Component b = Component.translatable("element.draxatomic." + f.fusionB().id());
            if (!ready) {
                if (HINTED.add(player.getUUID() + "/" + f.id())) {
                    player.sendSystemMessage(Component.translatable("message.draxatomic.fusion_hint", a, b, Element.FUSION_LEVEL)
                            .withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.ITALIC));
                }
                continue;
            }
            Magic.setState(player, st.withElement(f));
            player.sendSystemMessage(Component.translatable("message.draxatomic.fusion_discovered",
                    Component.translatable("element.draxatomic." + f.id()).withColor(f.color()).withStyle(ChatFormatting.BOLD), a, b)
                    .withStyle(ChatFormatting.LIGHT_PURPLE));
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.7F, 1.2F);
            Achievements.grant(player, "first_fusion");
        }
    }

    /** Un lodazal o pantano que ralentiza (reacción de tierra + agua). */
    static void slowField(ServerLevel level, ServerPlayer player, Vec3 at, double radius, int ticks) {
        Profile field = new Profile();
        field.parts = List.of();
        field.essence.add(MagicState.School.SLIME);
        field.count = Math.max(1, (int) Math.round(radius - 2.5));
        field.damage = 0;
        ZONES.add(new Zone(level, player.getUUID(), at, field, new int[] {ticks}));
        level.sendParticles(ParticleTypes.SPLASH, at.x, at.y + 0.3, at.z, 40, radius / 2, 0.1, radius / 2, 0);
    }

    /** Agujero negro (vacío + gravedad): traga a los enemigos cercanos durante 3 segundos. */
    static void blackHole(ServerLevel level, ServerPlayer player, Vec3 at, float damage) {
        Vec3 c = at.add(0, 1.5, 0);
        Fx3D.core(level, c, 10, 1.6, null);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.PORTAL_TRIGGER, SoundSource.PLAYERS, 1.0F, 0.5F);
        for (int k = 0; k < 12; k++) {
            int pulse = k;
            schedule(level, player, 1 + k * 5, () -> {
                level.sendParticles(ParticleTypes.REVERSE_PORTAL, c.x, c.y, c.z, 40, 2.5, 1.5, 2.5, 0.2);
                for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(7),
                        e -> e != player && e.isAlive() && !SlimeSkills.isFriend(e, player))) {
                    Vec3 pull = c.subtract(e.position()).normalize().scale(0.35);
                    e.push(pull.x, pull.y * 0.6 + 0.05, pull.z);
                    e.hurtMarked = true;
                    if (pulse % 3 == 2) {
                        e.invulnerableTime = 0;
                        e.hurtServer(level, level.damageSources().indirectMagic(player, player), damage * 0.15F);
                    }
                }
                if (pulse == 11) {
                    level.sendParticles(ModParticles.SHOCKWAVE.value(), c.x, c.y, c.z, 1, 0, 0, 0, 0);
                    level.playSound(null, c.x, c.y, c.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.0F, 1.6F);
                }
            });
        }
    }

    /** Guarda lo que el jugador tejió en la pantalla (lo valida: solo hechizos que conoce, sin repetir). */
    static void save(ServerPlayer player, int slot, List<Integer> ordinals) {
        if (slot < 0 || slot >= SLOTS || ordinals.size() > MAX_PARTS) return;
        List<MagicState.Spell> parts = new ArrayList<>();
        List<Element> elements = new ArrayList<>();
        for (int o : ordinals) {
            if (o >= ELEMENT_OFFSET && o < ELEMENT_OFFSET + Element.values().length) {
                Element e = Element.values()[o - ELEMENT_OFFSET];
                if (elements.contains(e) || !Magic.state(player).knows(e) && !player.isCreative()) return;
                elements.add(e);
                continue;
            }
            if (o < 0 || o >= MagicState.Spell.values().length) return;
            MagicState.Spell spell = MagicState.Spell.values()[o];
            if (parts.contains(spell) || !Magic.knows(player, spell)) return;
            parts.add(spell);
        }
        if (parts.size() + elements.size() == 1) return;
        if (ordinals.isEmpty()) MagicFavorites.clearWeave(player, slot);
        Magic.setState(player, Magic.state(player).withWoven(slot, parts, elements));
        if (parts.size() + elements.size() > 0) {
            player.sendOverlayMessage(Component.translatable("message.draxatomic.weave_saved", name(parts, elements)).withStyle(ChatFormatting.LIGHT_PURPLE));
        }
    }
}
