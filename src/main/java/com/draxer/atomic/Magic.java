package com.draxer.atomic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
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
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredHolder;

/**
 * El sistema de magia: hechizos con tecla propia (R lanza, Z cambia), compresión de poder
 * (mantener V: el poder se condensa en niveles que multiplican el siguiente ataque), mejoras
 * con puntos de habilidad (K), y efectos sostenidos que gastan poder mientras están activos.
 */
@EventBusSubscriber(modid = DraxAtomic.MOD_ID)
public final class Magic {
    private Magic() {}

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<MagicState>> STATE = Mana.ATTACHMENTS.register("magic",
            () -> AttachmentType.builder(() -> MagicState.EMPTY).serialize(MagicState.CODEC).copyOnDeath().build());

    static void init() {
        MagicFavorites.init();
        ProjectionControl.init();
        Progression.init();
    }

    private static final int COMPRESS_COST = 40;
    /** Experiencia mágica por punto de habilidad. */
    public static final int XP_PER_POINT = 300;
    /** Fracciones de experiencia pendientes (por el multiplicador de la configuración). */
    private static final Map<UUID, Float> XP_REST = new HashMap<>();
    /** Un solo haz visual efímero por jugador, sincronizado como entidad rastreada. */
    private static final Map<UUID, ProjectionBeamEntity> PROJECTION_BEAMS = new HashMap<>();
    private static final DustParticleOptions VIOLET = new DustParticleOptions(0x8A3BFF, 1.3F);
    private static final DustParticleOptions DENSE = new DustParticleOptions(0x3A0A7A, 1.8F);
    private static final DustParticleOptions SMALL = new DustParticleOptions(0x8A3BFF, 0.7F);
    private static final DustParticleOptions SMALL_DENSE = new DustParticleOptions(0x3A0A7A, 0.8F);
    private static final DustParticleOptions CYAN = new DustParticleOptions(0x5FE6FF, 1.0F);

    /** Jugadores que mantienen la tecla de compresión, y ticks acumulados. */
    private static final Map<UUID, Integer> COMPRESSING = new HashMap<>();
    /** Ventana de contraataque abierta hasta este tick de juego. */
    private static final Map<UUID, Long> COUNTER = new HashMap<>();
    /** Ticks desde el último uso de la compresión (se disipa sola). */
    private static final Map<UUID, Integer> COMPRESSION_IDLE = new HashMap<>();

    public static MagicState state(Player player) {
        return player.getData(STATE);
    }

    private static void set(ServerPlayer player, MagicState state) {
        player.setData(STATE, state);
        sync(player);
    }

    /** Para Mastery, Grimoires y SpellWeaver (mismo guardado y sincronización). */
    static void setState(ServerPlayer player, MagicState state) {
        set(player, state);
    }

    public static void sync(ServerPlayer player) {
        MagicState s = state(player);
        List<Integer> levels = new ArrayList<>();
        for (MagicState.Upgrade u : MagicState.Upgrade.values()) levels.add(s.level(u));
        levels.add(player.getData(Vampires.TOLERANCE)); // al final: tolerancia extra (Fragmentos de Aurora)
        // Y después: fatiga, versos cantados (-1 si no canta), juramentos y sello.
        levels.add(MageBody.fatigue(player));
        levels.add(MageBody.verses(player));
        levels.add(MageBody.vows(player));
        levels.add(MageBody.sealed(player) ? 1 : 0);
        PacketDistributor.sendToPlayer(player, new MagicPayloads.Sync(s.spell(), s.compression(), s.toggles(), s.points(), s.xp(), levels));
        // Lo que sabe: hechizos aprendidos, combinaciones y maestría (para la pantalla K y el HUD).
        List<Integer> mastery = new ArrayList<>();
        for (MagicState.Spell spell : MagicState.Spell.values()) mastery.add(knows(player, spell) ? s.masteryXp(spell) : -1);
        List<Integer> woven = new ArrayList<>();
        for (int slot = 0; slot < SpellWeaver.SLOTS; slot++) {
            List<MagicState.Spell> parts = s.woven(slot);
            List<Element> elements = s.wovenElements(slot);
            woven.add(parts.size() + elements.size());
            for (MagicState.Spell part : parts) woven.add(part.ordinal());
            for (Element e : elements) woven.add(SpellWeaver.ELEMENT_OFFSET + e.ordinal());
        }
        PacketDistributor.sendToPlayer(player, new MagicPayloads.Knowledge(s.stability(), s.weave(), mastery,
                woven, MagicFavorites.sync(player), ProjectionControl.get(player).ordinal(), Progression.meditationFocus(player)));
        int known = 0;
        List<Integer> elementMastery = new ArrayList<>();
        for (Element e : Element.values()) {
            boolean knowsIt = s.knows(e) || player.isCreative();
            if (knowsIt) known |= e.bit();
            elementMastery.add(knowsIt ? Math.max(s.masteryXp(e), s.affinity() == e.ordinal() ? Mastery.xpFor(Mastery.COMBO_LEVEL) : 0) : -1);
        }
        PacketDistributor.sendToPlayer(player, new MagicPayloads.Elements(known, s.affinity(), elementMastery));
    }

    // ---------------------------------------------------------------- multiplicadores

    public static int maxManaBonus(Player player) {
        return 50 * state(player).level(MagicState.Upgrade.RESERVOIR);
    }

    public static int regenBonus(Player player) {
        return 2 * state(player).level(MagicState.Upgrade.FLOW);
    }

    /** Costo real: con Eficiencia y el Despertar. */
    public static int cost(Player player, int base) {
        MagicState s = state(player);
        return (int) Math.ceil(cost(base, s.level(MagicState.Upgrade.EFFICIENCY), s.on(MagicState.Spell.AWAKENING))
                * MageBody.costFactor(player));
    }

    static int cost(int base, int efficiencyLevel, boolean awakened) {
        double c = base * (1.0 - efficiency(efficiencyLevel));
        if (awakened) c *= 0.5;
        return (int) Math.ceil(c);
    }

    /** Costo de un hechizo: el global (Eficiencia, Despertar) y además su maestría. */
    public static int spellCost(Player player, MagicState.Spell spell) {
        if (spell.cost() <= 0) return 0;
        return Math.max(1, (int) Math.ceil(cost(player, spell.cost()) * Mastery.costFactor(player, spell)));
    }

    /** Potencia de un hechizo: la global y además su maestría. */
    public static float power(Player player, MagicState.Spell spell) {
        return power(player) * Mastery.powerFactor(player, spell);
    }

    /**
     * Rendimiento decreciente para los niveles por encima de los normales: los primeros
     * {@code normal} niveles dan {@code per} cada uno; los demás se acercan a {@code cap} sin pasarlo.
     */
    static double diminishing(int level, int normal, double per, double cap) {
        if (level <= normal) return level * per;
        double base = normal * per;
        return base + (cap - base) * (1.0 - Math.pow(0.85, level - normal));
    }

    /** Eficiencia: 10 % por nivel hasta el 3; después se acerca al 70 %. */
    static double efficiency(int level) {
        return diminishing(level, 3, 0.1, 0.7);
    }

    public static float power(Player player) {
        MagicState s = state(player);
        int p = s.level(MagicState.Upgrade.POWER);
        // Poder: +15 % por nivel hasta el 3; después +10 % por nivel, sin tope.
        float bonus = p <= 3 ? 0.15F * p : 0.45F + 0.10F * (p - 3);
        return (1.0F + bonus) * (s.on(MagicState.Spell.AWAKENING) ? 1.3F : 1.0F)
                * (s.on(MagicState.Spell.SHADOW_MODE) ? 1.2F : 1.0F) * MageBody.powerFactor(player);
    }

    public static float reach(Player player) {
        // Alcance: +15 % por nivel hasta el 3; después se acerca a +150 %.
        return 1.0F + (float) diminishing(state(player).level(MagicState.Upgrade.REACH), 3, 0.15, 1.5);
    }

    public static float chargeFactor(Player player) {
        // Carga del Atomic: −20 % por nivel hasta el 2; después se acerca a −75 %.
        return 1.0F - (float) diminishing(state(player).level(MagicState.Upgrade.ATOMIC), 2, 0.2, 0.75);
    }

    public static int maxCompression(Player player) {
        return 3 + state(player).level(MagicState.Upgrade.COMPRESSION) + player.getData(Vampires.TOLERANCE);
    }

    /** Usa la compresión acumulada: devuelve el multiplicador (1 = nada) y la vacía. */
    /** Niveles que se pueden comprimir por encima de la tolerancia del cuerpo. */
    public static final int OVERLOAD_LEVELS = 3;
    /** Probabilidad, por nivel de más, de que la técnica se disipe al soltarla. */
    public static final float OVERLOAD_FAIL_CHANCE = 0.25F;

    /** Niveles por encima de lo que el cuerpo tolera (0 = ninguno). */
    public static int overload(Player player) {
        return Math.max(0, state(player).compression() - maxCompression(player));
    }

    /** Mientras haya sobrecompresión: el cuerpo se daña cada segundo y se agrieta con luz. */
    private static void overloadTick(ServerLevel level, ServerPlayer player) {
        int over = overload(player);
        if (over <= 0) return;
        if (player.tickCount % 4 == 0) {
            for (int i = 0; i < 2 + over; i++) {
                level.sendParticles(ModParticles.LIGHT_SHARD.value(), player.getX() + (player.getRandom().nextDouble() - 0.5) * 0.7,
                        player.getY() + 0.2 + player.getRandom().nextDouble() * 1.6,
                        player.getZ() + (player.getRandom().nextDouble() - 0.5) * 0.7, 1, 0, 0, 0, 0);
            }
        }
        if (player.tickCount % 20 == 0) {
            player.hurtServer(level, level.damageSources().magic(), 1.5F * over);
            Fx3D.shards(level, player.position().add(0, 1.0, 0), 1 + over, 1.6, 20);
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.AMETHYST_BLOCK_BREAK,
                    SoundSource.PLAYERS, 0.8F, 0.5F);
        }
    }

    /**
     * Al soltar una técnica sobrecomprimida: puede que el cuerpo no la tolere y se disipe (como le
     * pasó a Aurora). Devuelve true si la técnica sale; false si se disipó (ya aplicó el castigo).
     */
    public static boolean tryRelease(ServerPlayer player) {
        int over = overload(player);
        if (over <= 0 || player.getRandom().nextFloat() >= OVERLOAD_FAIL_CHANCE * over) return true;
        dissipate((ServerLevel) player.level(), player, over);
        return false;
    }

    /** La técnica se deshace: estallido pequeño, daño al lanzador y se pierde toda la compresión. */
    public static void dissipate(ServerLevel level, LivingEntity caster, int over) {
        if (caster instanceof ServerPlayer p) set(p, state(p).withCompression(0));
        Vec3 c = caster.position().add(0, 1.0, 0);
        level.sendParticles(ParticleTypes.EXPLOSION, true, true, c.x, c.y, c.z, 3, 0.6, 0.6, 0.6, 0);
        level.sendParticles(ModParticles.LIGHT_SHARD.value(), true, true, c.x, c.y, c.z, 80, 1.5, 1.5, 1.5, 0.2);
        level.sendParticles(ModParticles.SHOCKWAVE.value(), true, true, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        Fx3D.shards(level, c, 10 + 3 * over, 4.0, 26);
        level.sendParticles(ModParticles.ENERGY_PETAL.value(), true, true, c.x, c.y, c.z, 120, 0.3, 0.3, 0.3, 1.2);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 2.0F, 0.4F);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.2F, 1.4F);
        caster.hurtServer(level, level.damageSources().magic(), 4.0F + 4.0F * over);
        caster.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.WEAKNESS, 200, 1));
        caster.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SLOWNESS, 100, 1));
        if (caster instanceof ServerPlayer sp) {
            sp.sendOverlayMessage(Component.translatable("message.draxatomic.dissipated").withStyle(ChatFormatting.RED, ChatFormatting.ITALIC));
            Achievements.grant(sp, "dissipated");
        }
    }

    /** Niveles de compresión acumulados. */
    public static int compressionLevel(Player player) {
        return state(player).compression();
    }

    /** Multiplicador que daría la compresión actual, sin gastarla. */
    public static float peekCompression(Player player) {
        int c = state(player).compression();
        return c <= 0 ? 1.0F : 1.0F + 0.6F * c;
    }

    public static float consumeCompression(ServerPlayer player) {
        return consumeCompression(player, Integer.MAX_VALUE);
    }

    private static float consumeCompression(ServerPlayer player, int limit) {
        float body = MageBody.release(player); // canto y desborde
        MagicState s = state(player);
        if (s.compression() <= 0) return body;
        int spent = Math.min(s.compression(), limit);
        float mult = (1.0F + 0.6F * spent) * body;
        set(player, s.withCompression(s.compression() - spent));
        ServerLevel level = (ServerLevel) player.level();
        Vec3 front = player.getEyePosition().add(player.getLookAngle().scale(2.5));
        level.sendParticles(ParticleTypes.SONIC_BOOM, front.x, front.y - 0.3, front.z, 1, 0, 0, 0, 0);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.6F, 1.6F);
        return mult;
    }

    /** Llamado por Mana.spend: el poder gastado da experiencia mágica y, cada 500, un punto. */
    static void addXp(ServerPlayer player, int spent) {
        if (spent <= 0) return;
        float scaled = spent * AtomicConfig.xpMultiplier() + XP_REST.getOrDefault(player.getUUID(), 0.0F);
        int gained = (int) scaled;
        XP_REST.put(player.getUUID(), scaled - gained);
        if (gained <= 0) return;
        MagicState s = state(player);
        int xp = s.xp() + gained;
        int points = s.points();
        while (xp >= XP_PER_POINT) {
            xp -= XP_PER_POINT;
            points++;
            player.sendSystemMessage(Component.translatable("message.draxatomic.skill_point").withStyle(ChatFormatting.LIGHT_PURPLE));
        }
        set(player, s.withPoints(points, xp));
    }

    public static void addPoints(ServerPlayer player, int points) {
        MagicState s = state(player);
        set(player, s.withPoints(s.points() + points, s.xp()));
    }

    // ---------------------------------------------------------------- acciones del cliente

    static void handle(ServerPlayer player, int action, int arg) {
        MagicState s = state(player);
        switch (action) {
            case MagicPayloads.NEXT, MagicPayloads.PREV -> {
                // Recorre los hechizos aprendidos y, después, los hechizos tejidos.
                int spells = MagicState.Spell.values().length;
                int total = spells + SpellWeaver.SLOTS;
                int step = action == MagicPayloads.NEXT ? 1 : -1;
                int at = s.weave() >= 0 ? spells + s.weave() : s.spell();
                for (int i = 0; i < total; i++) {
                    at = Math.floorMod(at + step, total);
                    if (at < spells ? knows(player, MagicState.Spell.values()[at]) : s.wovenSize(at - spells) >= 2) break;
                }
                if (at < spells) {
                    MagicState.Spell spell = MagicState.Spell.values()[at];
                    if (!knows(player, spell)) return;
                    changeSpell(player, s.withSpell(spell.ordinal()));
                    player.sendOverlayMessage(spellLine(player, spell));
                } else {
                    int slot = at - spells;
                    if (s.wovenSize(slot) < 2) return;
                    changeSpell(player, s.withWeave(slot));
                    player.sendOverlayMessage(Component.literal("✧ ").append(SpellWeaver.name(s.woven(slot), s.wovenElements(slot)))
                            .append(Component.literal(" · " + SpellWeaver.cost(player, s.woven(slot), s.wovenElements(slot))))
                            .withStyle(ChatFormatting.LIGHT_PURPLE));
                }
            }
            case MagicPayloads.SELECT -> {
                if (arg >= 100) {
                    if (s.wovenSize(arg - 100) >= 2) changeSpell(player, s.withWeave(arg - 100));
                } else {
                    changeSpell(player, s.withSpell(MagicState.Spell.of(arg).ordinal()));
                }
            }
            case MagicPayloads.SELECT_FAVORITE -> MagicFavorites.select(player, arg);
            case MagicPayloads.SELECT_CONTROL -> ProjectionControl.select(player, arg);
            case MagicPayloads.SELECT_MEDITATION_FOCUS -> Progression.selectMeditationFocus(player, arg);
            case MagicPayloads.CAST -> {
                if (ManaTorrent.active(player)) return;
                if (s.weave() >= 0) SpellWeaver.cast(player, s.weave());
                else if (arg == 1 && s.spell() == MagicState.Spell.PROJECTION.ordinal()
                        && ProjectionControl.get(player) != ProjectionControl.STANDARD) {
                    HOLDING.put(player.getUUID(), new Hold(new int[] {0}, new float[] {1}, true));
                } else cast(player, MagicState.Spell.of(s.spell()));
            }
            case MagicPayloads.HOLD_START -> {
                if (arg == 1) {
                    MageBody.startChant(player);
                    return;
                }
                if (ManaTorrent.active(player)) return;
                stopProjectionVisual(player.getUUID());
                HOLDING.computeIfAbsent(player.getUUID(), id -> new Hold(new int[] {0}, new float[] {1}, false));
            }
            case MagicPayloads.HOLD_STOP -> {
                if (arg == 1) {
                    MageBody.finishChant(player);
                    return;
                }
                Hold hold = HOLDING.remove(player.getUUID());
                if (!ManaTorrent.active(player)) stopProjectionVisual(player.getUUID());
                if (hold != null && hold.controlled() && hold.ticks()[0] < HOLD_DELAY
                        && s.weave() < 0 && s.spell() == MagicState.Spell.PROJECTION.ordinal() && player.isAlive()) {
                    cast(player, MagicState.Spell.PROJECTION);
                }
            }
            case MagicPayloads.COMPRESS_START -> {
                if (MageBody.canCompress(player)) COMPRESSING.put(player.getUUID(), 0);
                else player.sendOverlayMessage(Component.translatable("vow.draxatomic.blocked.compression").withStyle(ChatFormatting.DARK_PURPLE));
            }
            case MagicPayloads.VOW -> MageBody.toggleVow(player, arg);
            case MagicPayloads.COMPRESS_STOP -> COMPRESSING.remove(player.getUUID());
            case MagicPayloads.BUY -> buy(player, MagicState.Upgrade.values()[Math.floorMod(arg, MagicState.Upgrade.values().length)]);
            default -> ElementalArts.handle(player, action);
        }
    }

    @SubscribeEvent
    public static void onProjectionOwnerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ManaTorrent.stop(player);
            HOLDING.remove(player.getUUID());
            stopProjectionVisual(player.getUUID());
            Mastery.forget(player.getUUID());
            SpellWeaver.forget(player.getUUID());
            Progression.resetMeditation(player);
        }
    }

    @SubscribeEvent
    public static void onProjectionOwnerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ManaTorrent.stop(player);
            HOLDING.remove(player.getUUID());
            stopProjectionVisual(player.getUUID());
            SpellWeaver.cancelWorldEffects(player.getUUID());
            Progression.resetMeditation(player);
        }
    }

    @SubscribeEvent
    public static void onProjectionServerStopped(ServerStoppedEvent event) {
        PROJECTION_BEAMS.clear();
        ManaTorrent.clear();
        SpellWeaver.clearTransientEffects();
        Progression.clearMeditation();
    }

    private static void changeSpell(ServerPlayer player, MagicState state) {
        if (HOLDING.containsKey(player.getUUID()) && HOLDING.get(player.getUUID()).controlled()) {
            selectWithStoppedChannel(player, state);
        } else {
            set(player, state);
        }
    }

    static void selectWithStoppedChannel(ServerPlayer player, MagicState state) {
        HOLDING.remove(player.getUUID());
        if (!ManaTorrent.active(player)) stopProjectionVisual(player.getUUID());
        set(player, state);
    }

    private static Component spellLine(Player player, MagicState.Spell spell) {
        int cost = spellCost(player, spell);
        return Component.translatable("message.draxatomic.spell_selected",
                Component.translatable("spell.draxatomic." + spell.id()).withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD), cost);
    }

    private static void buy(ServerPlayer player, MagicState.Upgrade upgrade) {
        MagicState s = state(player);
        int level = s.level(upgrade);
        int price = upgrade.price(level);
        if (s.points() < price) return;
        set(player, s.withSkill(upgrade, level + 1).withPoints(s.points() - price, s.xp()));
        Mana.sync(player);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 1.0F, 1.2F);
    }

    // ---------------------------------------------------------------- hechizos

    static boolean knows(ServerPlayer player, MagicState.Spell spell) {
        return player.isCreative() || (state(player).learned() & spell.bit()) != 0
                || (spell.blood() && Vampires.knowsBloodMagic(player));
    }

    static void learn(ServerPlayer player, MagicState.Spell spell) {
        set(player, state(player).learn(spell));
        player.sendOverlayMessage(spellLine(player, spell));
    }

    static void cast(ServerPlayer player, MagicState.Spell spell) {
        ServerLevel level = (ServerLevel) player.level();
        MagicState s = state(player);
        if (!knows(player, spell)) {
            player.sendOverlayMessage(Component.translatable("message.draxatomic.need_grimoire"));
            return;
        }
        Progression.dailyProgress(player, Progression.Daily.CAST, 1);
        if (spell.blood() && !Vampires.knowsBloodMagic(player) && !player.isCreative()) {
            player.sendOverlayMessage(Component.translatable("message.draxatomic.blood_unknown").withStyle(ChatFormatting.DARK_RED));
            return;
        }
        if (!(spell.toggle() && s.on(spell))) {
            Component why = MageBody.blocked(player, null);
            if (why != null) {
                player.sendOverlayMessage(why);
                return;
            }
        }
        if (spell.toggle()) {
            boolean active = s.on(spell);
            if (!active) {
                if (spell == MagicState.Spell.SHADOW_MODE && SlimeSuit.pieces(player) < 4) {
                    player.sendOverlayMessage(Component.translatable("message.draxatomic.shadow_needs_suit").withStyle(ChatFormatting.GRAY));
                    return;
                }
                if (spell == MagicState.Spell.AWAKENING && Mana.get(player) < Mana.max(player) * 0.95) {
                    player.sendOverlayMessage(Component.translatable("message.draxatomic.awakening_full").withStyle(ChatFormatting.RED));
                    return;
                }
                if (!Mana.spend(player, spellCost(player, spell))) {
                    noPower(player, spellCost(player, spell));
                    return;
                }
            }
            set(player, s.withToggle(spell, !active));
            if (spell == MagicState.Spell.SHADOW_MODE && !active) shadowEnter(level, player);
            player.sendOverlayMessage(Component.translatable(active ? "message.draxatomic.spell_off" : "message.draxatomic.spell_on",
                    Component.translatable("spell.draxatomic." + spell.id())).withStyle(active ? ChatFormatting.GRAY : ChatFormatting.LIGHT_PURPLE));
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    active ? SoundEvents.BEACON_DEACTIVATE : SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.8F, 1.4F);
            if (active && spell == MagicState.Spell.SHADOW_STEALTH) player.removeEffect(MobEffects.INVISIBILITY);
            return;
        }
        int cost = spellCost(player, spell);
        if (spell != MagicState.Spell.SLIME_FORGE && !Mana.spend(player, cost)) {
            noPower(player, cost);
            return;
        }
        if (!s.on(MagicState.Spell.CONCEAL)) MagicCircle.cast(level, player, spell.school().color());
        switch (spell) {
            case SHADOW_STEP -> shadowStep(level, player);
            case PROJECTION -> projection(level, player);
            case COUNTER -> openCounter(level, player, Mastery.level(player, spell) >= Mastery.MAX_LEVEL ? 24 : 14, false);
            case SLIME_PLATFORM -> platform(level, player);
            case MANA_SENSE -> sense(level, player);
            case SLIME_FORGE -> forge(level, player);
            case SUMMON_GARDEN -> summonGarden(level, player);
            case BLOOD_LANCE -> bloodLance(level, player);
            case BAT_FORM -> batForm(level, player);
            default -> {}
        }
    }

    private static final DustParticleOptions SHADOW_SMOKE = new DustParticleOptions(0x0A0612, 1.8F);
    /** Abre la ventana de contraataque. */
    static void openCounter(ServerLevel level, ServerPlayer player, int ticks, boolean unused) {
        COUNTER.put(player.getUUID(), level.getGameTime() + ticks);
        level.sendParticles(SMALL, player.getX(), player.getY() + 0.5, player.getZ(), 20, 0.5, 0.25, 0.5, 0);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SHIELD_BLOCK.value(), SoundSource.PLAYERS, 0.8F, 1.6F);
    }

    /** Entrar en modo Shadow: estallido de sombra y una frase al azar. */
    private static void shadowEnter(ServerLevel level, ServerPlayer player) {
        level.sendParticles(ModParticles.SHADOW_SMOKE.value(), true, false, player.getX(), player.getY() + 1, player.getZ(), 60, 0.6, 1.0, 0.6, 0.05);
        level.sendParticles(SMALL_DENSE, true, false, player.getX(), player.getY() + 1, player.getZ(), 30, 0.8, 1.0, 0.8, 0.05);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.PLAYERS, 0.6F, 1.6F);
        int line = 1 + player.getRandom().nextInt(4);
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(player) < 32 * 32) {
                p.sendSystemMessage(Component.translatable("message.draxatomic.shadow_line" + line, player.getDisplayName())
                        .withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.ITALIC));
            }
        }
        Achievements.grant(player, "shadow_mode");
    }

    /** Lanza de sangre: atraviesa en línea recta y te cura con parte del daño. */
    private static void bloodLance(ServerLevel level, ServerPlayer player) {
        bloodLance(level, player, 1.0F, 0.3F);
    }

    /** {@code mult}: potencia extra; {@code heal}: parte del daño que te cura (Lanza carmesí: más). */
    static void bloodLance(ServerLevel level, ServerPlayer player, float mult, float heal) {
        Vec3 look = player.getLookAngle();
        Vec3 from = player.getEyePosition().add(0, -0.2, 0);
        Vec3 to = from.add(look.scale(28 * reach(player)));
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.MISS) to = hit.getLocation();
        double length = from.distanceTo(to);
        for (double d = 1; d < length; d += 0.35) {
            Vec3 p = from.add(look.scale(d));
            level.sendParticles(ModParticles.BLOOD_DROP.value(), true, false, p.x, p.y, p.z, 1, 0.03, 0.03, 0.03, 0);
        }
        Fx3D.lance(level, from.add(look.scale(1.5)), to, "minecraft:red_stained_glass");
        float damage = 12.0F * power(player, MagicState.Spell.BLOOD_LANCE) * mult;
        float healed = 0;
        int hits = 0;
        Vec3 dir = to.subtract(from);
        for (Entity e : level.getEntities(player, new AABB(from, to).inflate(1.2))) {
            if (!(e instanceof LivingEntity) || SlimeSkills.isFriend(e, player)) continue;
            Vec3 c = e.getBoundingBox().getCenter();
            double t = Math.max(0, Math.min(1, c.subtract(from).dot(dir) / dir.lengthSqr()));
            if (c.distanceTo(from.add(dir.scale(t))) > 0.8 + e.getBbWidth()) continue;
            e.hurtServer(level, level.damageSources().indirectMagic(player, player), damage);
            healed += damage * heal;
            if (e instanceof Enemy && hits++ < 4) Mastery.gain(player, MagicState.Spell.BLOOD_LANCE, 5, e);
            level.sendParticles(ModParticles.SHADOW_SMOKE.value(), c.x, c.y, c.z, 12, 0.3, 0.3, 0.3, 0.05);
        }
        if (healed > 0) player.heal(Math.min(heal > 0.3F ? 20.0F : 10.0F, healed));
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.EVOKER_CAST_SPELL, SoundSource.PLAYERS, 1.0F, 0.6F);
    }

    /** Forma de murciélagos: te deshaces en murciélagos y vuelas unos segundos sin poder ser tocado. */
    private static void batForm(ServerLevel level, ServerPlayer player) {
        BloodLordEntity.bats(level, player.position().add(0, 1, 0), 30);
        player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 60, 0, false, false));
        player.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 30, 1, false, false));
        player.addEffect(new MobEffectInstance(MobEffects.SPEED, 80, 2, false, false));
        player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 100, 0, false, false));
        player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 60, 4, false, false));
        Vec3 push = player.getLookAngle().multiply(1.6, 0, 1.6);
        player.push(push.x, 0.5, push.z);
        player.hurtMarked = true;
        BAT_TRAIL.put(player.getUUID(), 60);
        if (inCombat(player)) Mastery.gain(player, MagicState.Spell.BAT_FORM, 4, null);
        loseTrail(level, player, 0);
    }

    /** Ticks que le quedan al rastro de murciélagos de cada jugador. */
    private static final Map<UUID, Integer> BAT_TRAIL = new HashMap<>();

    private static void batTrailTick(ServerLevel level, ServerPlayer player) {
        Integer left = BAT_TRAIL.get(player.getUUID());
        if (left == null) return;
        if (left <= 0) {
            BAT_TRAIL.remove(player.getUUID());
            BloodLordEntity.bats(level, player.position().add(0, 1, 0), 16);
            return;
        }
        BAT_TRAIL.put(player.getUUID(), left - 1);
        if (left % 2 == 0) {
            level.sendParticles(ModParticles.SHADOW_SMOKE.value(), player.getX(), player.getY() + 1, player.getZ(), 4, 0.5, 0.5, 0.5, 0.02);
            level.sendParticles(ParticleTypes.SMOKE, player.getX(), player.getY() + 1, player.getZ(), 3, 0.4, 0.4, 0.4, 0.01);
        }
    }

    private static void noPower(ServerPlayer player, int cost) {
        player.sendOverlayMessage(Component.translatable("message.draxatomic.no_power", cost).withStyle(ChatFormatting.RED));
    }

    /** Paso sombra: aparece hasta 10 bloques adelante, dañando a lo que atraviesa. */
    private static void shadowStep(ServerLevel level, ServerPlayer player) {
        shadowStep(level, player, consumeCompression(player));
    }

    /**
     * Con compresión, el paso llega mucho más lejos (×1,6, ×2,2... de distancia) y el daño crece con
     * la distancia recorrida: cuanto más lejos te lanzas, más fuerte cortas.
     */
    static void shadowStep(ServerLevel level, ServerPlayer player, float comp) {
        Vec3 look = player.getLookAngle();
        Vec3 from = player.getEyePosition();
        double dist = 10 * reach(player) * comp;
        Vec3 to = from.add(look.scale(dist));
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.MISS) to = hit.getLocation().subtract(look.scale(0.8));
        for (double d = 0; d < from.distanceTo(to); d += 0.5) {
            Vec3 p = from.add(look.scale(d));
            level.sendParticles(DENSE, p.x, p.y - 0.4, p.z, 2, 0.15, 0.3, 0.15, 0);
        }
        float travelled = (float) from.distanceTo(to);
        int hits = 0;
        for (Entity e : level.getEntities(player, new AABB(from, to).inflate(1.2))) {
            if (e instanceof LivingEntity && !SlimeSkills.isFriend(e, player)) {
                e.hurtServer(level, level.damageSources().playerAttack(player),
                        6.0F * power(player, MagicState.Spell.SHADOW_STEP) * comp * (1.0F + travelled / 10.0F));
                if (e instanceof Enemy && hits++ < 4) Mastery.gain(player, MagicState.Spell.SHADOW_STEP, 5, e);
            }
        }
        Mastery.gain(player, MagicState.Spell.SHADOW_STEP, travelled / 4.0F, null);
        player.teleportTo(to.x, to.y - player.getEyeHeight() + 0.1, to.z);
        player.fallDistance = 0;
        level.playSound(null, to.x, to.y, to.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8F, 1.8F);
    }

    /** Proyección: un rayo de poder condensado que atraviesa todo en línea recta. */
    private static void projection(ServerLevel level, ServerPlayer player) {
        projection(level, player, projectionCompression(player) * power(player, MagicState.Spell.PROJECTION), false);
    }

    private static float projectionCompression(ServerPlayer player) {
        return ProjectionControl.get(player) == ProjectionControl.RESERVE
                ? consumeCompression(player, 1) : consumeCompression(player);
    }

    /**
     * El rayo. {@code channel}: rayo continuo mientras se mantiene la tecla (menos daño por tick,
     * sin el estallido final ni el sonido fuerte en cada pulso).
     */
    static void projection(ServerLevel level, ServerPlayer player, float mult, boolean channel) {
        projection(level, player, mult, channel, false);
    }

    static BlockHitResult projectionImpact(ServerLevel level, ServerPlayer player, Vec3 from, Vec3 look) {
        Vec3 to = from.add(look.scale(48 * reach(player)));
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
    }

    private static void projection(ServerLevel level, ServerPlayer player, float mult, boolean channel, boolean guidance) {
        Vec3 look = player.getLookAngle();
        Vec3 from = player.getEyePosition().add(0, -0.2, 0);
        BlockHitResult hit = projectionImpact(level, player, from, look);
        Vec3 to = hit.getLocation();
        double width = 0.6 + 0.25 * (mult - 1);
        // La apariencia no altera el ancho de impacto ni la frecuencia de daño.
        // En canalización se dibuja un pulso cada cuatro ticks, no en cada golpe.
        if (!channel || guidance || player.tickCount % 4 < 2) {
            projectionVisual(level, player, from, to, mult, channel, hit.getType() != HitResult.Type.MISS);
        }
        AABB box = new AABB(from, to).inflate(width + 1);
        int hits = 0;
        for (Entity e : level.getEntities(player, box)) {
            if (!(e instanceof LivingEntity) || SlimeSkills.isFriend(e, player)) continue;
            Vec3 c = e.getBoundingBox().getCenter();
            Vec3 dir = to.subtract(from);
            double t = Math.max(0, Math.min(1, c.subtract(from).dot(dir) / dir.lengthSqr()));
            if (c.distanceTo(from.add(dir.scale(t))) > width + e.getBbWidth()) continue;
            e.invulnerableTime = 0;
            e.hurtServer(level, level.damageSources().indirectMagic(player, player), (channel ? 4.0F : 20.0F) * mult);
            e.push(look.x * (channel ? 0.25 : 0.8), channel ? 0.02 : 0.2, look.z * (channel ? 0.25 : 0.8));
            e.hurtMarked = true;
            if (e instanceof Enemy && hits++ < 4) Mastery.gain(player, MagicState.Spell.PROJECTION, channel ? 0.5F : 4.0F, e);
        }
        if (channel) {
            if (player.tickCount % 8 == 0) {
                level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_AMBIENT, SoundSource.PLAYERS, 1.2F, 1.6F);
            }
            return;
        }
        // Con compresión alta, el final del rayo estalla.
        if (mult >= 2.0F) {
            AtomicBlast.detonateAt(level, player, to, Math.round(2 + mult), 15.0F * mult, false);
        }
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 1.5F, 0.6F);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.7F, 1.4F);
    }

    /** Actualiza un único estado visual por jugador; no modifica el pulso de daño ni su alcance. */
    private static void projectionVisual(ServerLevel level, ServerPlayer player, Vec3 from, Vec3 to, float mult,
                                         boolean channel, boolean impact) {
        updateProjectionVisual(level, player, from, to, projectionVisualRadius(mult), channel, impact);
    }

    static void updateProjectionVisual(ServerLevel level, ServerPlayer player, Vec3 from, Vec3 to, float radius,
                                       boolean channel, boolean impact) {
        UUID id = player.getUUID();
        ProjectionBeamEntity beam = PROJECTION_BEAMS.get(id);
        if (beam != null && (beam.isRemoved() || beam.level() != level)) {
            stopProjectionVisual(id);
            beam = null;
        }

        if (beam == null) {
            beam = ShadowGarden.PROJECTION_BEAM.value().create(level, EntitySpawnReason.TRIGGERED);
            if (beam == null) return;
            beam.configure(id, from, to, radius, channel, impact);
            if (!level.addFreshEntity(beam)) return;
            PROJECTION_BEAMS.put(id, beam);
            return;
        }

        beam.configure(id, from, to, radius, channel, impact);
    }

    private static float projectionVisualRadius(float mult) {
        return (float) Math.min(0.55, 0.25 + 0.02 * Math.max(0, mult - 1));
    }

    static void stopProjectionVisual(UUID id) {
        ProjectionBeamEntity beam = PROJECTION_BEAMS.remove(id);
        if (beam != null && !beam.isRemoved()) beam.discard();
    }

    static void forgetProjectionBeam(ProjectionBeamEntity beam) {
        UUID owner = beam.owner();
        if (owner != null) PROJECTION_BEAMS.remove(owner, beam);
    }

    // ---------------------------------------------------------------- hechizos continuos

    /** Tecla de lanzar mantenida: ticks y multiplicador de compresión tomado al empezar. */
    private record Hold(int[] ticks, float[] mult, boolean controlled) {}

    private static final Map<UUID, Hold> HOLDING = new HashMap<>();
    /** Ticks que hay que mantener la tecla para que el hechizo pase a ser continuo (un toque es un lanzamiento normal). */
    private static final int HOLD_DELAY = 8;

    /**
     * Proyección: mantenida, es un rayo continuo (cuesta poco poder cada 2 ticks).
     * Paso sombra: mantenido, encadena un desplazamiento cada 8 ticks.
     * La compresión se toma una vez al empezar y potencia todo lo que dure.
     */
    private static void holdTick(ServerLevel level, ServerPlayer player) {
        Hold hold = HOLDING.get(player.getUUID());
        if (hold == null) return;
        MagicState.Spell spell = MagicState.Spell.of(state(player).spell());
        if (!player.isAlive() || hold.controlled() && (spell != MagicState.Spell.PROJECTION || state(player).weave() >= 0)) {
            HOLDING.remove(player.getUUID());
            stopProjectionVisual(player.getUUID());
            return;
        }
        if (state(player).weave() >= 0 || spell != MagicState.Spell.PROJECTION && spell != MagicState.Spell.SHADOW_STEP) {
            stopProjectionVisual(player.getUUID());
            return;
        }
        if (!knows(player, spell)) return;
        int t = ++hold.ticks()[0];
        if (t < HOLD_DELAY) return;
        if (t == HOLD_DELAY) {
            if (!hold.controlled()) {
                hold.mult()[0] = spell == MagicState.Spell.PROJECTION ? projectionCompression(player) : consumeCompression(player);
            }
            player.sendOverlayMessage(Component.translatable("message.draxatomic.channel",
                    Component.translatable("spell.draxatomic." + spell.id())).withStyle(ChatFormatting.LIGHT_PURPLE));
        }
        float comp = hold.mult()[0];
        if (spell == MagicState.Spell.PROJECTION) {
            boolean guidance = hold.controlled() && ProjectionControl.get(player) == ProjectionControl.GUIDANCE;
            if (guidance && t % 2 != 0) {
                Vec3 from = player.getEyePosition().add(0, -0.2, 0);
                BlockHitResult hit = projectionImpact(level, player, from, player.getLookAngle());
                projectionVisual(level, player, from, hit.getLocation(), comp * power(player, spell), true,
                        hit.getType() != HitResult.Type.MISS);
            }
            if (t % 2 != 0) return;
            int cost = Math.max(1, spellCost(player, spell) / 8);
            if (!Mana.spend(player, cost)) {
                noPower(player, cost);
                HOLDING.remove(player.getUUID());
                stopProjectionVisual(player.getUUID());
                return;
            }
            if (hold.controlled() && t == HOLD_DELAY) {
                hold.mult()[0] = projectionCompression(player);
                comp = hold.mult()[0];
            }
            projection(level, player, comp * power(player, MagicState.Spell.PROJECTION), true, guidance);
        } else {
            if ((t - HOLD_DELAY) % 8 != 0) return;
            int cost = spellCost(player, spell);
            if (!Mana.spend(player, cost)) {
                noPower(player, cost);
                HOLDING.remove(player.getUUID());
                return;
            }
            shadowStep(level, player, comp);
        }
    }

    // Bloques temporales de las plataformas: posición → tick en que desaparecen.
    private record Temp(ServerLevel level, BlockPos pos, long until) {}

    private static final List<Temp> TEMP_BLOCKS = new ArrayList<>();

    /** Plataforma de slime: un piso de 5×5 bajo los pies que dura 8 segundos. */
    private static void platform(ServerLevel level, ServerPlayer player) {
        // Entrena si te salva de una caída (no parado en el suelo).
        if (!player.onGround() && player.fallDistance > 2) Mastery.gain(player, MagicState.Spell.SLIME_PLATFORM, 5, null);
        BlockPos center = player.blockPosition().below();
        long until = level.getGameTime() + 160;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                BlockPos p = center.offset(dx, 0, dz);
                if (level.getBlockState(p).isAir()) {
                    level.setBlock(p, Blocks.AMETHYST_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
                    TEMP_BLOCKS.add(new Temp(level, p.immutable(), until));
                }
            }
        }
        player.fallDistance = 0;
        level.playSound(null, center, SoundEvents.SLIME_BLOCK_PLACE, SoundSource.PLAYERS, 1.0F, 0.8F);
    }

    /** Detección de maná: los enemigos cercanos brillan a través de las paredes. */
    private static void sense(ServerLevel level, ServerPlayer player) {
        double r = 48 * reach(player);
        int found = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(r),
                e -> e instanceof Enemy && e.isAlive())) {
            e.addEffect(new MobEffectInstance(MobEffects.GLOWING, 240, 0, false, false));
            found++;
        }
        for (int i = 0; i < 48; i++) {
            double a = i * Math.PI * 2 / 48;
            level.sendParticles(CYAN, player.getX() + Math.cos(a) * 3, player.getY() + 0.2, player.getZ() + Math.sin(a) * 3, 1, 0, 0, 0, 0);
        }
        Mastery.gain(player, MagicState.Spell.MANA_SENSE, Math.min(8, found), null);
        player.sendOverlayMessage(Component.translatable("message.draxatomic.sense", found).withStyle(ChatFormatting.AQUA));
        if (AtomicConfig.manaWorld()) player.sendSystemMessage(ManaWorld.report(player).copy().withStyle(ChatFormatting.DARK_AQUA));
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.5F, 0.8F);
    }

    /** Forja de slime: repara el equipo con poder (1 de poder = 2 de durabilidad). */
    private static void forge(ServerLevel level, ServerPlayer player) {
        int repaired = 0;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack stack = player.getItemBySlot(slot);
            if (stack.isEmpty() || !stack.isDamageableItem() || stack.getDamageValue() <= 0) continue;
            int need = (stack.getDamageValue() + 1) / 2;
            int pay = Math.min(need, Mana.get(player));
            if (pay <= 0 || !Mana.spend(player, pay)) break;
            stack.setDamageValue(Math.max(0, stack.getDamageValue() - pay * 2));
            repaired++;
        }
        if (repaired > 0) {
            level.sendParticles(SMALL, player.getX(), player.getY() + 0.5, player.getZ(), 30, 0.5, 0.25, 0.5, 0);
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ANVIL_USE, SoundSource.PLAYERS, 0.6F, 1.5F);
        }
        Mastery.gain(player, MagicState.Spell.SLIME_FORGE, 3 * repaired, null);
        player.sendOverlayMessage(Component.translatable("message.draxatomic.forge", repaired).withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    /** Convocatoria: tus integrantes de la Shadow Garden aparecen a tu lado. */
    private static void summonGarden(ServerLevel level, ServerPlayer player) {
        Achievements.grant(player, "shadow_garden");
        int count = 0;
        for (ShadowAllyEntity ally : level.getEntitiesOfClass(ShadowAllyEntity.class, player.getBoundingBox().inflate(256),
                a -> a.isOwnedBy(player))) {
            double a = count * Math.PI * 2 / 7;
            ally.teleportTo(player.getX() + Math.cos(a) * 2, player.getY(), player.getZ() + Math.sin(a) * 2);
            ally.arrive();
            count++;
        }
        if (inCombat(player)) Mastery.gain(player, MagicState.Spell.SUMMON_GARDEN, 2 * count, null);
        player.sendOverlayMessage(Component.translatable("message.draxatomic.summon", count).withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    // ---------------------------------------------------------------- cada tick

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (TEMP_BLOCKS.isEmpty()) return;
        Iterator<Temp> it = TEMP_BLOCKS.iterator();
        while (it.hasNext()) {
            Temp t = it.next();
            if (t.level().getGameTime() < t.until()) continue;
            if (t.level().getBlockState(t.pos()).is(Blocks.AMETHYST_BLOCK)) {
                t.level().setBlock(t.pos(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
            it.remove();
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ServerLevel level = (ServerLevel) player.level();
        ManaTorrent.tick(level, player);
        compressionTick(level, player);
        flightTick(level, player);
        holdTick(level, player);
        batTrailTick(level, player);
        if (player.tickCount % 20 == 0) togglesTick(level, player);
        glide(level, player);
    }

    /** Mantener V: cada ~1,5 s condensa 40 de poder en un nivel de compresión. */
    private static void compressionTick(ServerLevel level, ServerPlayer player) {
        UUID id = player.getUUID();
        MagicState s = state(player);
        Integer t = COMPRESSING.get(id);
        if (t != null) {
            COMPRESSION_IDLE.put(id, 0);
            int interval = ManaWorld.scaleCompression(player, Math.max(6, 30 - 6 * s.level(MagicState.Upgrade.COMPRESSION)));
            int ticks = t + 1;
            COMPRESSING.put(id, ticks);
            // Aura que se cierra sobre la mano.
            // Energía que converge desde el anillo exterior hasta el cuerpo.
            double progress = (ticks % interval) / (double) interval;
            double r = 2.8 - progress * 2.45;
            if (ticks % 2 == 0) {
                int levelEnergy = Math.min(6, s.compression());
                int spokes = 6 + levelEnergy * 2;
                for (int i = 0; i < spokes; i++) {
                    double a = ticks * 0.4 + i * Math.PI * 2 / spokes;
                    double y = player.getY() + 0.2 + (i % 3) * 0.48;
                    level.sendParticles(s.compression() >= 2 ? SMALL_DENSE : SMALL,
                            player.getX() + Math.cos(a) * r, y, player.getZ() + Math.sin(a) * r,
                            1, -Math.cos(a) * 0.10, 0.06, -Math.sin(a) * 0.10, 0.02);
                }
                // Descargas violetas alrededor del cuerpo: crecen con la compresión, con tope fijo.
                if (s.compression() > 0 && ticks % 4 == 0) {
                    for (int i = 0; i < Math.min(6, s.compression()); i++) {
                        double a = ticks * 0.27 + i * Math.PI * 2 / Math.min(6, s.compression());
                        double y = player.getY() + 0.35 + (i % 3) * 0.55;
                        level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                                player.getX() + Math.cos(a) * 0.45, y, player.getZ() + Math.sin(a) * 0.45,
                                1, Math.cos(a) * 0.08, (i % 2 == 0 ? 0.08 : -0.08), Math.sin(a) * 0.08, 0.01);
                    }
                }
            }
            if (ticks % interval == 0 && s.compression() < maxCompression(player) + OVERLOAD_LEVELS) {
                if (Mana.drain(player, cost(player, COMPRESS_COST))) {
                    int next = s.compression() + 1;
                    set(player, s.withCompression(next));
                    level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.RESPAWN_ANCHOR_CHARGE,
                            SoundSource.PLAYERS, 0.8F, 0.6F + 0.25F * s.compression());
                    int over = next - maxCompression(player);
                    if (over > 0) {
                        // Sobrecompresión: el cuerpo empieza a romperse.
                        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.GLASS_BREAK,
                                SoundSource.PLAYERS, 1.0F, 0.5F + 0.1F * over);
                        player.sendOverlayMessage(Component.translatable("message.draxatomic.overload", next, over,
                                Math.round(OVERLOAD_FAIL_CHANCE * over * 100)).withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
                    } else {
                        player.sendOverlayMessage(Component.translatable("message.draxatomic.compression", next,
                                Math.round((0.6F * next) * 100)).withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD));
                    }
                }
            }
        }
        overloadTick(level, player);
        if (t != null) {
            // nada más mientras se comprime
        } else if (s.compression() > 0) {
            // Si no se usa, la compresión se disipa: un nivel cada 15 s.
            // Dentro del Santuario la magia comprimida es lo único que no se pierde: no se disipa.
            int idle = Cities.inSanctuary(level, player) ? 0 : COMPRESSION_IDLE.merge(id, 1, Integer::sum);
            if (player.tickCount % 8 == 0) {
                level.sendParticles(SMALL_DENSE, player.getX(), player.getY() + 0.1, player.getZ(), Math.min(12, s.compression() * 2), 0.4, 0.02, 0.4, 0);
                for (int i = 0; i < Math.min(6, s.compression()); i++) {
                    double a = player.tickCount * 0.21 + i * Math.PI / 3;
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, player.getX() + Math.cos(a) * 0.5,
                            player.getY() + 0.35 + (i % 3) * 0.5, player.getZ() + Math.sin(a) * 0.5,
                            1, Math.cos(a) * 0.06, 0.04, Math.sin(a) * 0.06, 0.01);
                }
            }
            if (idle >= 300) {
                COMPRESSION_IDLE.put(id, 0);
                set(player, s.withCompression(s.compression() - 1));
            }
        }
    }

    /** Hechizos sostenidos: cada segundo cobran su costo y aplican su efecto. */
    /** ¿Está peleando? (golpeó o lo golpearon hace menos de 5 s). */
    static boolean inCombat(Player player) {
        return player.tickCount - player.getLastHurtMobTimestamp() < 100 || player.tickCount - player.getLastHurtByMobTimestamp() < 100;
    }

    private static boolean enemiesNear(ServerLevel level, Player player) {
        return !level.getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(16), m -> m instanceof Enemy).isEmpty();
    }

    /** Maestría de los sostenidos: solo entrenan cuando sirven de algo. */
    private static void togglesMastery(ServerLevel level, ServerPlayer player, MagicState s) {
        boolean combat = inCombat(player);
        if (s.on(MagicState.Spell.SHADOW_STEALTH) && enemiesNear(level, player)) Mastery.gain(player, MagicState.Spell.SHADOW_STEALTH, 1, null);
        if (s.on(MagicState.Spell.CONCEAL) && player.tickCount % 40 == 0 && enemiesNear(level, player)) Mastery.gain(player, MagicState.Spell.CONCEAL, 1, null);
        if (s.on(MagicState.Spell.SHADOW_MODE) && combat) Mastery.gain(player, MagicState.Spell.SHADOW_MODE, 1, null);
        if (s.on(MagicState.Spell.AWAKENING) && combat) Mastery.gain(player, MagicState.Spell.AWAKENING, 2, null);
        if (s.on(MagicState.Spell.BLOOD_DRAIN) && combat) Mastery.gain(player, MagicState.Spell.BLOOD_DRAIN, 1, null);
    }

    private static void togglesTick(ServerLevel level, ServerPlayer player) {
        MagicState s = state(player);
        if (s.toggles() == 0) return;
        togglesMastery(level, player, s);
        if (s.on(MagicState.Spell.SHADOW_STEALTH)) {
            if (!Mana.drain(player, 3)) {
                off(player, MagicState.Spell.SHADOW_STEALTH);
            } else {
                player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 40, 0, false, false));
                loseTrail(level, player, 0);
            }
        }
        if (state(player).on(MagicState.Spell.CONCEAL)) {
            if (player.tickCount % 40 == 0 && !Mana.drain(player, 1)) off(player, MagicState.Spell.CONCEAL);
            else loseTrail(level, player, 10);
        }
        if (state(player).on(MagicState.Spell.SHADOW_MODE)) {
            if (SlimeSuit.pieces(player) < 4 || !Mana.drain(player, 3)) {
                off(player, MagicState.Spell.SHADOW_MODE);
            } else {
                player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 40, 0, false, false));
                player.addEffect(new MobEffectInstance(MobEffects.SPEED, 40, 0, false, false));
                player.addEffect(new MobEffectInstance(MobEffects.JUMP_BOOST, 40, 0, false, false));
                // A los pies: el humo sube pero no tapa la vista en primera persona.
                level.sendParticles(ModParticles.SHADOW_SMOKE.value(), player.getX(), player.getY() + 0.1, player.getZ(), 4, 0.4, 0.05, 0.4, 0.005);
                level.sendParticles(SMALL, player.getX(), player.getY() + 0.05, player.getZ(), 3, 0.5, 0.02, 0.5, 0);
            }
        }
        if (state(player).on(MagicState.Spell.BLOOD_DRAIN)) {
            if (!Mana.drain(player, 2)) off(player, MagicState.Spell.BLOOD_DRAIN);
            else level.sendParticles(ModParticles.BLOOD_DROP.value(), player.getX(), player.getY() + 0.1, player.getZ(), 4, 0.5, 0.02, 0.5, 0);
        }
        if (state(player).on(MagicState.Spell.AWAKENING)) {
            int drain = Math.max(1, Mana.max(player) / 20);
            if (!Mana.drain(player, drain)) {
                off(player, MagicState.Spell.AWAKENING);
            } else {
                player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 40, 1, false, false));
                player.addEffect(new MobEffectInstance(MobEffects.SPEED, 40, 1, false, false));
                player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 40, 0, false, false));
                player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 40, 0, false, false));
                level.sendParticles(SMALL_DENSE, player.getX(), player.getY() + 0.1, player.getZ(), 10, 0.6, 0.02, 0.6, 0.01);
            }
        }
    }

    private static void off(ServerPlayer player, MagicState.Spell spell) {
        set(player, state(player).withToggle(spell, false));
        player.sendOverlayMessage(Component.translatable("message.draxatomic.spell_off",
                Component.translatable("spell.draxatomic." + spell.id())).withStyle(ChatFormatting.GRAY));
    }

    /** Los monstruos más lejos que {@code distance} pierden tu rastro (salvo si los atacaste hace poco). */
    private static void loseTrail(ServerLevel level, ServerPlayer player, double distance) {
        if (player.tickCount - player.getLastHurtMobTimestamp() < 100) return;
        for (Mob mob : level.getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(32))) {
            if (mob.getTarget() == player && mob.distanceTo(player) > distance) mob.setTarget(null);
        }
    }

    /** Planeo: con el traje completo, agachado mientras caes, bajas suave y avanzas. */
    // ---------------------------------------------------------------- vuelo

    private static final java.util.Set<UUID> FLYING = new java.util.HashSet<>();
    /** Poder de vuelo pendiente de cobrar (fracciones), por jugador. */
    private static final Map<UUID, Float> FLIGHT_DEBT = new HashMap<>();
    private static final float BASE_FLY_SPEED = 0.05F;

    /** Mejora de Vuelo: +20 % de velocidad por nivel hasta el 3 (luego se acerca a +200 %). */
    static float flightSpeed(Player player) {
        return BASE_FLY_SPEED * (1.0F + (float) diminishing(state(player).level(MagicState.Upgrade.FLIGHT), 3, 0.2, 2.0));
    }

    /** Mejora de Vuelo: −15 % de gasto por nivel hasta el 3 (luego se acerca a −80 %). */
    static float flightDrainFactor(Player player) {
        return 1.0F - (float) diminishing(state(player).level(MagicState.Upgrade.FLIGHT), 3, 0.15, 0.8);
    }

    /**
     * Vuelo mágico: mientras el hechizo está activo puedes volar como en creativo (doble salto
     * para despegar). Flotar quieto gasta 1 de poder por segundo; volar en movimiento, 3.
     * Al apagarse o quedarte sin poder, bajas suave en vez de caer.
     */
    private static void flightTick(ServerLevel level, ServerPlayer player) {
        boolean on = state(player).on(MagicState.Spell.FLIGHT);
        boolean free = player.isCreative() || player.isSpectator();
        if (on && !free) {
            float speed = flightSpeed(player);
            if (!player.getAbilities().mayfly || Math.abs(player.getAbilities().getFlyingSpeed() - speed) > 1.0E-4F) {
                player.getAbilities().mayfly = true;
                player.getAbilities().setFlyingSpeed(speed);
                player.onUpdateAbilities();
            }
            FLYING.add(player.getUUID());
            if (player.getAbilities().flying) {
                player.fallDistance = 0;
                boolean moving = player.getDeltaMovement().horizontalDistanceSqr() > 0.003;
                if (player.tickCount % 20 == 0) {
                    float debt = FLIGHT_DEBT.getOrDefault(player.getUUID(), 0.0F) + (moving ? 3.0F : 1.0F) * flightDrainFactor(player);
                    int pay = (int) debt;
                    FLIGHT_DEBT.put(player.getUUID(), debt - pay);
                    if (pay > 0 && !Mana.drain(player, pay)) off(player, MagicState.Spell.FLIGHT);
                    else if (moving && player.tickCount % 40 == 0) Mastery.gain(player, MagicState.Spell.FLIGHT, 1, null);
                }
                if (player.tickCount % 3 == 0) {
                    level.sendParticles(SMALL, player.getX(), player.getY() - 0.1, player.getZ(), 3, 0.3, 0.05, 0.3, 0.01);
                }
            }
        } else if (FLYING.remove(player.getUUID()) && !free) {
            boolean wasFlying = player.getAbilities().flying;
            player.getAbilities().mayfly = false;
            player.getAbilities().flying = false;
            player.getAbilities().setFlyingSpeed(BASE_FLY_SPEED);
            player.onUpdateAbilities();
            if (wasFlying) player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 160, 0, false, true));
        }
    }

    private static void glide(ServerLevel level, ServerPlayer player) {
        if (player.onGround() || !player.isShiftKeyDown() || player.getDeltaMovement().y > -0.05
                || player.getAbilities().flying || SlimeSuit.pieces(player) < 4) return;
        if (player.tickCount % 10 == 0 && !Mana.drain(player, 1)) return;
        player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 10, 0, false, false));
        player.fallDistance = 0;
        if (player.tickCount % 3 == 0) {
            level.sendParticles(SMALL, player.getX(), player.getY() - 0.2, player.getZ(), 2, 0.4, 0.05, 0.4, 0);
        }
    }

    // ---------------------------------------------------------------- daño recibido

    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ServerLevel level = (ServerLevel) player.level();
        // Contraataque: dentro de la ventana, el golpe cuerpo a cuerpo vuelve al atacante.
        Long until = COUNTER.get(player.getUUID());
        if (until != null && level.getGameTime() <= until && event.getSource().getDirectEntity() instanceof LivingEntity attacker
                && attacker != player) {
            COUNTER.remove(player.getUUID());
            event.setCanceled(true);
            float mult = consumeCompression(player) * power(player, MagicState.Spell.COUNTER);
            attacker.hurtServer(level, level.damageSources().playerAttack(player), event.getAmount() * 2.0F * mult + 6.0F);
            Mastery.gain(player, MagicState.Spell.COUNTER, 12, attacker);
            Vec3 push = attacker.position().subtract(player.position()).normalize().scale(1.2);
            attacker.push(push.x, 0.3, push.z);
            attacker.hurtMarked = true;
            level.sendParticles(ParticleTypes.SWEEP_ATTACK, attacker.getX(), attacker.getY() + 1, attacker.getZ(), 3, 0.3, 0.3, 0.3, 0);
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1.2F, 0.7F);
            return;
        }
        // Armadura de slime: el poder absorbe el daño (4 de poder por punto de daño).
        if (state(player).on(MagicState.Spell.SLIME_ARMOR)) {
            float amount = event.getAmount();
            int need = (int) Math.ceil(amount * 4 * Mastery.costFactor(player, MagicState.Spell.SLIME_ARMOR));
            int have = Mana.get(player);
            if (have >= need) {
                Mana.drain(player, need);
                Mastery.gain(player, MagicState.Spell.SLIME_ARMOR, amount * 1.5F, null);
                event.setCanceled(true);
                level.sendParticles(SMALL, player.getX(), player.getY() + 0.5, player.getZ(), 12, 0.4, 0.25, 0.4, 0);
                level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SLIME_BLOCK_HIT, SoundSource.PLAYERS, 0.8F, 0.9F);
            } else {
                Mana.drain(player, have);
                event.setAmount(amount - have / 4.0F);
                off(player, MagicState.Spell.SLIME_ARMOR);
                level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.0F, 0.6F);
            }
        }
    }

    // ---------------------------------------------------------------- sincronización

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }
}
