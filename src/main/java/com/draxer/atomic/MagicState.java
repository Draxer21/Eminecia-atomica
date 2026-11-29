package com.draxer.atomic;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;

/**
 * Lo que el jugador sabe de magia y lo que tiene activo. Se guarda con él y se conserva al morir.
 *
 * @param spell       hechizo seleccionado (índice de {@link Spell})
 * @param compression nivel de compresión acumulado (0 = nada)
 * @param toggles     hechizos sostenidos activos (bits de {@link Spell#bit()})
 * @param points      puntos de habilidad sin gastar
 * @param xp          poder gastado desde el último punto ganado
 * @param skills      nivel de cada mejora (id de {@link Upgrade})
 */
public record MagicState(int spell, int compression, int toggles, int points, int xp, Map<String, Integer> skills, int learned) {
    public static final MagicState EMPTY = new MagicState(0, 0, 0, 0, 0, Map.of(), 0);

    public static final com.mojang.serialization.MapCodec<MagicState> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.INT.optionalFieldOf("spell", 0).forGetter(MagicState::spell),
            Codec.INT.optionalFieldOf("compression", 0).forGetter(MagicState::compression),
            Codec.INT.optionalFieldOf("toggles", 0).forGetter(MagicState::toggles),
            Codec.INT.optionalFieldOf("points", 0).forGetter(MagicState::points),
            Codec.INT.optionalFieldOf("xp", 0).forGetter(MagicState::xp),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("skills", Map.of()).forGetter(MagicState::skills),
            Codec.INT.optionalFieldOf("learned", -1).forGetter(MagicState::learned))
            .apply(i, MagicState::new));

    public MagicState learn(Spell selected) {
        return new MagicState(selected.ordinal(), compression, toggles, points, xp, skills, learned | selected.bit());
    }

    public int level(Upgrade upgrade) {
        return skills.getOrDefault(upgrade.id(), 0);
    }

    public boolean on(Spell spell) {
        return (toggles & spell.bit()) != 0;
    }

    public MagicState withSpell(int value) {
        return new MagicState(value, compression, toggles, points, xp, skills, learned);
    }

    public MagicState withCompression(int value) {
        return new MagicState(spell, value, toggles, points, xp, skills, learned);
    }

    public MagicState withToggle(Spell spell, boolean active) {
        int t = active ? toggles | spell.bit() : toggles & ~spell.bit();
        return new MagicState(this.spell, compression, t, points, xp, skills, learned);
    }

    public MagicState withPoints(int points, int xp) {
        return new MagicState(spell, compression, toggles, points, xp, skills, learned);
    }

    public MagicState withSkill(Upgrade upgrade, int level) {
        Map<String, Integer> map = new HashMap<>(skills);
        map.put(upgrade.id(), level);
        return new MagicState(spell, compression, toggles, points, xp, map, learned);
    }

    /** Hechizos: los de "toggle" se mantienen activos y gastan poder mientras duran. */
    public enum Spell {
        SHADOW_STEP("shadow_step", 15, false),
        PROJECTION("projection", 30, false),
        COUNTER("counter", 10, false),
        SLIME_PLATFORM("slime_platform", 10, false),
        MANA_SENSE("mana_sense", 20, false),
        SLIME_FORGE("slime_forge", 0, false),
        SUMMON_GARDEN("summon_garden", 25, false),
        SLIME_ARMOR("slime_armor", 0, true),
        SHADOW_STEALTH("shadow_stealth", 10, true),
        CONCEAL("conceal", 0, true),
        AWAKENING("awakening", 0, true),
        OVERLOAD("overload", 0, true),
        // Magia de sangre (se aprende bebiendo la Sangre de Crimson).
        BLOOD_LANCE("blood_lance", 25, false),
        BAT_FORM("bat_form", 30, false),
        BLOOD_DRAIN("blood_drain", 10, true),
        // Modo Shadow (requiere el traje de slime completo).
        SHADOW_MODE("shadow_mode", 20, true),
        // Vuelo: sostenido, gasta poder mientras está activo (más si vuelas que si flotas).
        FLIGHT("flight", 20, true);

        private final String id;
        private final int cost;
        private final boolean toggle;

        Spell(String id, int cost, boolean toggle) {
            this.id = id;
            this.cost = cost;
            this.toggle = toggle;
        }

        public String id() {
            return id;
        }

        /** Costo base al lanzar (o al activar, si es sostenido). */
        public int cost() {
            return cost;
        }

        public boolean toggle() {
            return toggle;
        }

        /** Hechizos de sangre: hace falta conocer la magia de sangre. */
        public boolean blood() {
            return this == BLOOD_LANCE || this == BAT_FORM || this == BLOOD_DRAIN;
        }

        public int bit() {
            return 1 << ordinal();
        }

        public static Spell of(int index) {
            Spell[] all = values();
            return all[Math.floorMod(index, all.length)];
        }
    }

    /** Mejoras del árbol de habilidades. Subir al nivel n cuesta n puntos. */
    public enum Upgrade {
        EFFICIENCY("efficiency", 3),
        POWER("power", 3),
        REACH("reach", 3),
        RESERVOIR("reservoir", 3),
        FLOW("flow", 3),
        COMPRESSION("compression", 2),
        ATOMIC("atomic", 2),
        // Traje de slime
        SUIT_GUARD("suit_guard", 3),
        SUIT_WARD("suit_ward", 3),
        SUIT_SHADE("suit_shade", 3),
        // Vuelo
        FLIGHT("flight", 3);

        private final String id;
        private final int max;

        Upgrade(String id, int max) {
            this.id = id;
            this.max = max;
        }

        public String id() {
            return id;
        }

        /** Niveles "normales": hasta aquí cuesta nivel+1 puntos; después, cada vez mucho más. */
        public int max() {
            return max;
        }

        /** Puntos que cuesta pasar del nivel {@code level} al siguiente (sin tope de nivel). */
        public int price(int level) {
            if (level < max) return level + 1;
            // Pasado el máximo: el último precio normal +1, luego +2, +3... (3 → 4, 6, 9, 13, 18...).
            long k = level - max + 1;
            return (int) Math.min(1_000_000, max + k * (k + 1) / 2);
        }
    }
}
