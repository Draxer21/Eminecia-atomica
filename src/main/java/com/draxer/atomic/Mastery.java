package com.draxer.atomic;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * Maestría individual de cada hechizo: se entrena usándolo de verdad (golpear enemigos, recorrer
 * distancia, absorber daño...) y complementa a las mejoras globales del árbol.
 *
 * <ul>
 *   <li>10 niveles. Cada nivel: −2 % de costo y +3 % de potencia.</li>
 *   <li>Hitos: en el nivel 5 (−5 % y +5 % extra) y en el 10 (−5 % y +10 % extra). Las combinaciones
 *   de hechizos piden maestría 3 en ambos para descubrirse.</li>
 *   <li>Contra el abuso: tope de experiencia por hechizo y por minuto, y golpear una y otra vez al
 *   mismo objetivo rinde cada vez menos.</li>
 * </ul>
 */
public final class Mastery {
    private Mastery() {}

    public static final int MAX_LEVEL = 10;
    /** Nivel de maestría que piden las combinaciones para descubrirse solas. */
    public static final int COMBO_LEVEL = 3;

    /** Experiencia total para llegar al nivel {@code level} (150, 300... 2750 para el 10). */
    public static int xpFor(int level) {
        return 25 * level * (level + 1);
    }

    public static int level(int xp) {
        int lvl = 0;
        while (lvl < MAX_LEVEL && xp >= xpFor(lvl + 1)) lvl++;
        return lvl;
    }

    public static int level(Player player, MagicState.Spell spell) {
        return level(Magic.state(player).masteryXp(spell));
    }

    /** Multiplicador del costo (1 = sin cambio; 0,70 en el nivel 10). */
    public static float costFactor(int level) {
        return 1.0F - 0.02F * level - (level >= 5 ? 0.05F : 0) - (level >= 10 ? 0.05F : 0);
    }

    /** Multiplicador de potencia (1 = sin cambio; 1,45 en el nivel 10). */
    public static float powerFactor(int level) {
        return 1.0F + 0.03F * level + (level >= 5 ? 0.05F : 0) + (level >= 10 ? 0.10F : 0);
    }

    public static int level(Player player, Element element) {
        if (Magic.state(player).affinity() == element.ordinal() && Magic.state(player).masteryXp(element) < xpFor(COMBO_LEVEL)) return COMBO_LEVEL;
        return level(Magic.state(player).masteryXp(element));
    }

    public static float costFactor(Player player, MagicState.Spell spell) {
        return costFactor(level(player, spell));
    }

    public static float powerFactor(Player player, MagicState.Spell spell) {
        return powerFactor(level(player, spell));
    }

    // ---------------------------------------------------------------- ganar experiencia

    private record Window(long minute, int[] gained) {}

    /** Experiencia ganada este minuto, por jugador y hechizo. */
    private static final Map<String, Window> WINDOWS = new HashMap<>();
    /** Último objetivo golpeado y cuántas veces seguidas, por jugador y hechizo. */
    private static final Map<String, Object[]> STREAKS = new HashMap<>();

    /**
     * Experiencia por un uso útil del hechizo. {@code target}: a quién afectó (null si no aplica);
     * golpear muchas veces seguidas al mismo objetivo rinde cada vez menos.
     */
    public static void gain(ServerPlayer player, MagicState.Spell spell, float amount, Entity target) {
        if (!Magic.state(player).knows(spell) && !spell.blood()) return;
        gain(player, spell.id(), Component.translatable("spell.draxatomic." + spell.id()), amount, target);
    }

    /** Experiencia de maestría de un elemento (al tejerlo y golpear con él). */
    public static void gain(ServerPlayer player, Element element, float amount, Entity target) {
        if (!Magic.state(player).knows(element)) return;
        gain(player, element.key(), Component.translatable("element.draxatomic." + element.id()), amount, target);
    }

    private static void gain(ServerPlayer player, String id, Component name, float amount, Entity target) {
        if (amount <= 0 || player.isCreative()) return;
        String key = player.getUUID() + "/" + id;
        if (target != null) {
            Object[] streak = STREAKS.get(key);
            UUID who = target.getUUID();
            if (streak != null && who.equals(streak[0])) {
                int n = (Integer) streak[1] + 1;
                streak[1] = n;
                if (n > 4) amount *= (float) Math.max(0.1, Math.pow(0.6, n - 4));
            } else {
                STREAKS.put(key, new Object[] {who, 1});
            }
        }
        long minute = player.level().getGameTime() / 1200;
        Window w = WINDOWS.get(key);
        if (w == null || w.minute() != minute) {
            w = new Window(minute, new int[] {0});
            WINDOWS.put(key, w);
        }
        int room = AtomicConfig.masteryPerMinute() - w.gained()[0];
        int xp = Math.min(room, Math.round(amount * AtomicConfig.masteryMultiplier()));
        if (xp <= 0) return;
        w.gained()[0] += xp;
        add(player, id, name, xp);
    }

    /** Experiencia directa (grimorios repetidos, entrenamientos): sin tope por minuto. */
    public static void add(ServerPlayer player, MagicState.Spell spell, int xp) {
        add(player, spell.id(), Component.translatable("spell.draxatomic." + spell.id()), xp);
    }

    public static void add(ServerPlayer player, Element element, int xp) {
        add(player, element.key(), Component.translatable("element.draxatomic." + element.id()), xp);
    }

    private static void add(ServerPlayer player, String id, Component name, int xp) {
        MagicState s = Magic.state(player);
        int before = s.mastery().getOrDefault(id, 0);
        int cap = xpFor(MAX_LEVEL);
        if (before >= cap) return;
        int after = Math.min(cap, before + xp);
        Magic.setState(player, s.withMastery(id, after));
        int from = level(before);
        int to = level(after);
        if (to > from) {
            boolean milestone = to == 5 || to == 10;
            player.sendSystemMessage(Component.translatable(milestone ? "message.draxatomic.mastery_milestone" : "message.draxatomic.mastery_up",
                    name, to)
                    .withStyle(milestone ? ChatFormatting.GOLD : ChatFormatting.LIGHT_PURPLE));
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                    milestone ? SoundEvents.UI_TOAST_CHALLENGE_COMPLETE : SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6F, 1.3F);
            if (to == MAX_LEVEL) Achievements.grant(player, "spell_master");
        }
    }

    static void forget(UUID player) {
        String prefix = player + "/";
        WINDOWS.keySet().removeIf(k -> k.startsWith(prefix));
        STREAKS.keySet().removeIf(k -> k.startsWith(prefix));
    }
}
