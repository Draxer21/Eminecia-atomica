package com.draxer.atomic;

import com.mojang.serialization.Codec;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;

/**
 * El cuerpo del mago: la magia también pasa por quien la usa.
 *
 * <ul>
 *   <li><b>Canto</b> (Shift + mantener R): cada verso completado (1 s, 0,6 s con maestría 7) suma +30 %
 *   al hechizo, hasta 3 versos. Un golpe fuerte rompe el canto. Un hechizo cantado cansa la mitad.</li>
 *   <li><b>Fatiga</b>: lanzar seguido cansa; con fatiga alta la recarga baja y el cuerpo se resiente.
 *   Al llegar al 100 % el siguiente hechizo se <b>desborda</b>: sale al doble pero estalla también
 *   sobre ti.</li>
 *   <li><b>Juramentos</b>: hasta 2 restricciones elegidas a cambio de poder. Romper uno sella tu magia
 *   un día entero (la recarga a la mitad y no puedes jurar de nuevo).</li>
 * </ul>
 */
@EventBusSubscriber(modid = DraxAtomic.MOD_ID)
public final class MageBody {
    private MageBody() {}

    // ================================================================ juramentos

    public enum Vow {
        /** Solo de noche: de día no puedes lanzar. */
        NIGHT("night"),
        /** Sin armadura (el traje de slime sí vale). Ponerte armadura rompe el juramento. */
        NO_ARMOR("no_armor"),
        /** Solo tu elemento de afinidad en artes, imbuir y tejidos. */
        ONE_ELEMENT("one_element"),
        /** Corazón expuesto: 3 corazones menos de vida máxima. */
        FRAGILE("fragile"),
        /** Sin compresión: no puedes comprimir poder (V). */
        NO_COMPRESSION("no_compression"),
        /** Precio de sangre: cada gasto de poder también cuesta medio corazón. */
        BLOOD_PRICE("blood_price");

        private final String id;

        Vow(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public int bit() {
            return 1 << ordinal();
        }
    }

    public static final int MAX_VOWS = 2;
    /** Lo que dura el sello por romper un juramento: un día de Minecraft. */
    private static final long SEAL_TICKS = 24000L;

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Integer>> VOWS = Mana.ATTACHMENTS.register("vows",
            () -> AttachmentType.builder(() -> 0).serialize(Codec.INT.fieldOf("value")).copyOnDeath().build());
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Long>> SEALED_UNTIL = Mana.ATTACHMENTS.register("vow_seal",
            () -> AttachmentType.builder(() -> 0L).serialize(Codec.LONG.fieldOf("value")).copyOnDeath().build());

    private static final Identifier FRAGILE_ID = Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "vow_fragile");

    public static int vows(Player player) {
        return player.getData(VOWS);
    }

    public static boolean has(Player player, Vow vow) {
        return (vows(player) & vow.bit()) != 0;
    }

    public static boolean sealed(Player player) {
        return player.getData(SEALED_UNTIL) > player.level().getGameTime();
    }

    /** Desde la pantalla de juramentos: jurar uno nuevo o romper uno (con Shift). */
    static void toggleVow(ServerPlayer player, int index) {
        Vow[] all = Vow.values();
        if (index < 0 || index >= all.length) return;
        Vow vow = all[index];
        if (has(player, vow)) {
            breakVows(player, vow);
            return;
        }
        if (sealed(player)) {
            player.sendOverlayMessage(Component.translatable("vow.draxatomic.sealed_wait",
                    (player.getData(SEALED_UNTIL) - player.level().getGameTime()) / 1200 + 1).withStyle(ChatFormatting.DARK_RED));
            return;
        }
        if (Integer.bitCount(vows(player)) >= MAX_VOWS) {
            player.sendOverlayMessage(Component.translatable("vow.draxatomic.max", MAX_VOWS).withStyle(ChatFormatting.GRAY));
            return;
        }
        if (vow == Vow.ONE_ELEMENT && Magic.state(player).affinityElement() == null) {
            player.sendOverlayMessage(Component.translatable("vow.draxatomic.no_affinity").withStyle(ChatFormatting.GRAY));
            return;
        }
        if (vow == Vow.NO_ARMOR && wearsArmor(player)) {
            player.sendOverlayMessage(Component.translatable("vow.draxatomic.take_off_armor").withStyle(ChatFormatting.GRAY));
            return;
        }
        player.setData(VOWS, vows(player) | vow.bit());
        ServerLevel level = (ServerLevel) player.level();
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.RESPAWN_ANCHOR_SET_SPAWN, SoundSource.PLAYERS, 1.0F, 0.6F);
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, player.getX(), player.getY() + 1, player.getZ(), 40, 0.6, 0.8, 0.6, 0.02);
        player.sendSystemMessage(Component.translatable("vow.draxatomic.taken", Component.translatable("vow.draxatomic." + vow.id()))
                .withStyle(ChatFormatting.GOLD));
        Achievements.grant(player, "binding_vow");
        applyAttributes(player);
        Magic.sync(player);
    }

    /** Romper un juramento: se pierden todos y la magia queda sellada un día. */
    static void breakVows(ServerPlayer player, Vow cause) {
        if (vows(player) == 0) return;
        player.setData(VOWS, 0);
        player.setData(SEALED_UNTIL, player.level().getGameTime() + SEAL_TICKS);
        ServerLevel level = (ServerLevel) player.level();
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.CHAIN_BREAK, SoundSource.PLAYERS, 1.5F, 0.5F);
        level.sendParticles(ParticleTypes.SMOKE, player.getX(), player.getY() + 1, player.getZ(), 40, 0.5, 0.8, 0.5, 0.05);
        player.sendSystemMessage(Component.translatable("vow.draxatomic.broken", Component.translatable("vow.draxatomic." + cause.id()))
                .withStyle(ChatFormatting.DARK_RED));
        applyAttributes(player);
        Magic.sync(player);
    }

    private static boolean wearsArmor(Player player) {
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack stack = player.getItemBySlot(slot);
            if (!stack.isEmpty() && !SlimeSuit.isSuit(stack)) return true;
        }
        return false;
    }

    private static void applyAttributes(ServerPlayer player) {
        var hp = player.getAttribute(Attributes.MAX_HEALTH);
        if (hp == null) return;
        if (has(player, Vow.FRAGILE)) {
            hp.addOrUpdateTransientModifier(new AttributeModifier(FRAGILE_ID, -6.0, AttributeModifier.Operation.ADD_VALUE));
            if (player.getHealth() > player.getMaxHealth()) player.setHealth(player.getMaxHealth());
        } else {
            hp.removeModifier(FRAGILE_ID);
        }
    }

    /** Potencia extra por los juramentos (la usan Magic.power y las artes). */
    public static float powerFactor(Player player) {
        int v = vows(player);
        if (v == 0) return 1.0F;
        float f = 1.0F;
        if ((v & Vow.NIGHT.bit()) != 0) f *= 1.35F;
        if ((v & Vow.NO_ARMOR.bit()) != 0) f *= 1.25F;
        if ((v & Vow.FRAGILE.bit()) != 0) f *= 1.4F;
        if ((v & Vow.BLOOD_PRICE.bit()) != 0) f *= 1.3F;
        return f;
    }

    /** Con el juramento de un solo elemento, la afinidad pega ×1,5. */
    public static float elementFactor(Player player, Element e) {
        return has(player, Vow.ONE_ELEMENT) && Magic.state(player).affinityElement() == e ? 1.5F : 1.0F;
    }

    public static float costFactor(Player player) {
        return has(player, Vow.NO_COMPRESSION) ? 0.75F : 1.0F;
    }

    /** Recarga: los juramentos la suben, el sello y la fatiga la bajan. */
    static float regenFactor(ServerPlayer player) {
        float f = 1.0F;
        if (has(player, Vow.NO_ARMOR)) f *= 1.5F;
        if (has(player, Vow.NO_COMPRESSION)) f *= 1.6F;
        if (sealed(player)) f *= 0.5F;
        if (fatigue(player) >= 60) f *= 0.75F;
        return f;
    }

    public static boolean canCompress(Player player) {
        return !has(player, Vow.NO_COMPRESSION);
    }

    /** Por qué no puedes lanzar ahora (juramentos), o null si puedes. {@code element} puede ser null. */
    static Component blocked(ServerPlayer player, Element element) {
        if (has(player, Vow.NIGHT) && player.level().isBrightOutside()) {
            return Component.translatable("vow.draxatomic.blocked.night").withStyle(ChatFormatting.DARK_PURPLE);
        }
        if (element != null && has(player, Vow.ONE_ELEMENT) && Magic.state(player).affinityElement() != element) {
            return Component.translatable("vow.draxatomic.blocked.element").withStyle(ChatFormatting.DARK_PURPLE);
        }
        return null;
    }

    /** Gasto de poder: precio de sangre y fatiga. */
    static void onSpend(ServerPlayer player, int amount, boolean continuous) {
        if (player.isCreative() || amount <= 0) return;
        if (has(player, Vow.BLOOD_PRICE) && !continuous && player.getHealth() > 2.0F) {
            player.setHealth(Math.max(1.0F, player.getHealth() - 1.0F));
        }
        float add = amount * (continuous ? 0.12F : 0.35F);
        if (CHANT_BONUS.containsKey(player.getUUID())) add *= 0.5F; // cantar es controlar
        addFatigue(player, add);
    }

    // ================================================================ fatiga y desborde

    private static final Map<UUID, Float> FATIGUE = new HashMap<>();
    private static final Set<UUID> OVERFLOW = new HashSet<>();
    private static final Map<UUID, Integer> LAST_SENT = new HashMap<>();

    public static int fatigue(Player player) {
        return Math.round(FATIGUE.getOrDefault(player.getUUID(), 0.0F));
    }

    private static void addFatigue(ServerPlayer player, float amount) {
        UUID id = player.getUUID();
        float before = FATIGUE.getOrDefault(id, 0.0F);
        float now = Math.min(100.0F, before + amount);
        FATIGUE.put(id, now);
        if (before < 60 && now >= 60) {
            player.sendOverlayMessage(Component.translatable("body.draxatomic.tired").withStyle(ChatFormatting.YELLOW));
        }
        if (now >= 100 && OVERFLOW.add(id)) {
            player.sendOverlayMessage(Component.translatable("body.draxatomic.overflow_ready").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 2.0F, 1.2F);
        }
    }

    /**
     * Al soltar un hechizo (la llaman la compresión y las artes): multiplicador por el canto y por el
     * desborde. El canto se consume aquí; el desborde estalla.
     */
    static float release(ServerPlayer player) {
        float mult = 1.0F;
        Integer verses = CHANT_BONUS.remove(player.getUUID());
        if (verses != null && verses > 0) mult *= 1.0F + 0.3F * verses;
        if (OVERFLOW.remove(player.getUUID())) {
            mult *= 2.0F;
            overflowBurst(player);
        }
        return mult;
    }

    private static void overflowBurst(ServerPlayer player) {
        ServerLevel level = (ServerLevel) player.level();
        Vec3 at = player.position().add(0, 1, 0);
        level.sendParticles(ModParticles.SHOCKWAVE.value(), true, true, at.x, at.y, at.z, 2, 0.5, 0.2, 0.5, 0);
        level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y, at.z, 6, 1.5, 0.8, 1.5, 0);
        level.sendParticles(ModParticles.ENERGY_PETAL.value(), at.x, at.y, at.z, 60, 2.0, 1.0, 2.0, 0.2);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.2F, 1.4F);
        float damage = 6.0F * Magic.power(player);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(5),
                e -> e != player && e.isAlive() && e instanceof Enemy && !SlimeSkills.isFriend(e, player))) {
            e.invulnerableTime = 0;
            e.hurtServer(level, level.damageSources().indirectMagic(player, player), damage);
            Vec3 push = e.position().subtract(player.position()).multiply(1, 0, 1).normalize().scale(1.2);
            e.push(push.x, 0.5, push.z);
            e.hurtMarked = true;
        }
        if (!player.isCreative()) player.hurtServer(level, level.damageSources().magic(), 3.0F);
        player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 100, 0));
        FATIGUE.put(player.getUUID(), 50.0F);
        player.sendOverlayMessage(Component.translatable("body.draxatomic.overflow").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        Achievements.grant(player, "overflow");
    }

    // ================================================================ canto

    /** Jugadores cantando: ticks desde que empezaron. */
    private static final Map<UUID, Integer> CHANTING = new HashMap<>();
    /** Versos completados, listos para el próximo hechizo. */
    private static final Map<UUID, Integer> CHANT_BONUS = new HashMap<>();
    public static final int MAX_VERSES = 3;

    static void startChant(ServerPlayer player) {
        if (blocked(player, null) != null) {
            player.sendOverlayMessage(blocked(player, null));
            return;
        }
        CHANTING.put(player.getUUID(), 0);
    }

    /** Al soltar: se lanza el hechizo elegido con los versos cantados. */
    static void finishChant(ServerPlayer player) {
        Integer ticks = CHANTING.remove(player.getUUID());
        if (ticks == null) return;
        int verses = Math.min(MAX_VERSES, ticks / verseTicks(player));
        if (verses > 0) CHANT_BONUS.put(player.getUUID(), verses);
        MagicState s = Magic.state(player);
        if (s.weave() >= 0) SpellWeaver.cast(player, s.weave());
        else Magic.cast(player, MagicState.Spell.of(s.spell()));
        // Si el hechizo no usó el canto (un sostenido, una plataforma...), se pierde.
        CHANT_BONUS.remove(player.getUUID());
        Magic.sync(player);
    }

    public static int verses(Player player) {
        Integer t = CHANTING.get(player.getUUID());
        return t == null ? -1 : Math.min(MAX_VERSES, t / verseTicks(player));
    }

    private static int verseTicks(Player player) {
        MagicState s = Magic.state(player);
        if (s.weave() >= 0) return 20;
        return Mastery.level(player, MagicState.Spell.of(s.spell())) >= 7 ? 12 : 20;
    }

    private static void chantTick(ServerLevel level, ServerPlayer player) {
        UUID id = player.getUUID();
        Integer t = CHANTING.get(id);
        if (t == null) return;
        int ticks = t + 1;
        CHANTING.put(id, ticks);
        player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 5, 1, false, false));
        int vt = verseTicks(player);
        if (ticks % 4 == 0) {
            level.sendParticles(ParticleTypes.ENCHANT, player.getX(), player.getY() + 1.2, player.getZ(), 6, 0.6, 0.6, 0.6, 0.6);
        }
        if (ticks % vt == 0 && ticks / vt <= MAX_VERSES) {
            int verse = ticks / vt;
            MagicState s = Magic.state(player);
            int color = s.weave() >= 0 ? 0xFFD54A : MagicState.Spell.of(s.spell()).school().color();
            for (int i = 0; i < verse; i++) MagicCircle.cast(level, player, color);
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS,
                    1.2F, 0.7F + 0.25F * verse);
            String school = s.weave() >= 0 ? "weave" : MagicState.Spell.of(s.spell()).school().id();
            player.sendOverlayMessage(Component.translatable("chant.draxatomic." + school + "." + verse)
                    .withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.ITALIC));
            if (verse == MAX_VERSES) Achievements.grant(player, "full_chant");
            Magic.sync(player);
        }
    }

    /** Un golpe fuerte rompe el canto. */
    @SubscribeEvent
    public static void onHurt(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getHealthDamage() < 2.0F) return;
        if (CHANTING.remove(player.getUUID()) != null) {
            player.sendOverlayMessage(Component.translatable("chant.draxatomic.broken").withStyle(ChatFormatting.GRAY));
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.8F, 1.4F);
            Magic.sync(player);
        }
    }

    // ================================================================ tick

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ServerLevel level = (ServerLevel) player.level();
        chantTick(level, player);
        if (player.tickCount % 20 != 0) return;
        UUID id = player.getUUID();
        // Descanso: la fatiga baja sola, más rápido quieto y agachado (meditando) o en un nodo.
        Float f = FATIGUE.get(id);
        if (f != null && !OVERFLOW.contains(id)) {
            float rest = 3.0F;
            if (player.isShiftKeyDown() && player.onGround() && player.getDeltaMovement().horizontalDistanceSqr() < 0.001) rest *= 3;
            if (ManaWorld.place(level, player.blockPosition()) == ManaWorld.Place.NODE) rest *= 2;
            float now = f - rest;
            if (now <= 0) FATIGUE.remove(id);
            else FATIGUE.put(id, now);
        }
        int fat = fatigue(player);
        if (fat >= 85) {
            player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 0, false, false));
            player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 30, 0, false, false));
        }
        // Juramento sin armadura: ponerse una pieza lo rompe.
        if (has(player, Vow.NO_ARMOR) && wearsArmor(player)) breakVows(player, Vow.NO_ARMOR);
        if (player.tickCount % 100 == 0) applyAttributes(player);
        Integer last = LAST_SENT.get(id);
        if (last == null || Math.abs(last - fat) >= 2 || (fat == 0) != (last == 0)) {
            LAST_SENT.put(id, fat);
            Magic.sync(player);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        CHANTING.remove(id);
        CHANT_BONUS.remove(id);
        LAST_SENT.remove(id);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            FATIGUE.remove(player.getUUID());
            OVERFLOW.remove(player.getUUID());
            applyAttributes(player);
        }
    }
}
