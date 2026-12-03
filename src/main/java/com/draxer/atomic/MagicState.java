package com.draxer.atomic;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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
 * @param learned     hechizos aprendidos (bits de {@link Spell#bit()}; -1 = mundo anterior a los grimorios: todos)
 * @param mastery     experiencia de maestría de cada hechizo (id de {@link Spell})
 * @param stability   estabilidad extra al tejer hechizos (Grimorios prohibidos leídos)
 * @param weave       hechizo tejido elegido (-1 = un hechizo normal)
 * @param woven       los hechizos tejidos: hasta {@link SpellWeaver#SLOTS}, cada uno una lista de ids de hechizos
 *                    (y de elementos, con el prefijo "el:")
 * @param elements    elementos aprendidos (bits de {@link Element#bit()})
 * @param affinity    afinidad elemental de nacimiento (índice de {@link Element}; -1 = aún sin asignar)
 */
public record MagicState(int spell, int compression, int toggles, int points, int xp, Map<String, Integer> skills, int learned,
                         Map<String, Integer> mastery, int stability, int weave, List<List<String>> woven, int elements, int affinity) {
    public static final MagicState EMPTY = new MagicState(0, 0, 0, 0, 0, Map.of(), 0, Map.of(), 0, -1, List.of(), 0, -1);

    public static final com.mojang.serialization.MapCodec<MagicState> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.INT.optionalFieldOf("spell", 0).forGetter(MagicState::spell),
            Codec.INT.optionalFieldOf("compression", 0).forGetter(MagicState::compression),
            Codec.INT.optionalFieldOf("toggles", 0).forGetter(MagicState::toggles),
            Codec.INT.optionalFieldOf("points", 0).forGetter(MagicState::points),
            Codec.INT.optionalFieldOf("xp", 0).forGetter(MagicState::xp),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("skills", Map.of()).forGetter(MagicState::skills),
            Codec.INT.optionalFieldOf("learned", -1).forGetter(MagicState::learned),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("mastery", Map.of()).forGetter(MagicState::mastery),
            Codec.INT.optionalFieldOf("stability", 0).forGetter(MagicState::stability),
            Codec.INT.optionalFieldOf("weave", -1).forGetter(MagicState::weave),
            Codec.STRING.listOf().listOf().optionalFieldOf("woven", List.of()).forGetter(MagicState::woven),
            Codec.INT.optionalFieldOf("elements", 0).forGetter(MagicState::elements),
            Codec.INT.optionalFieldOf("affinity", -1).forGetter(MagicState::affinity))
            .apply(i, MagicState::new));

    public MagicState learn(Spell selected) {
        return new MagicState(selected.ordinal(), compression, toggles, points, xp, skills, learned | selected.bit(), mastery, stability, -1, woven, elements, affinity);
    }

    public int level(Upgrade upgrade) {
        return skills.getOrDefault(upgrade.id(), 0);
    }

    public boolean knows(Spell spell) {
        return (learned & spell.bit()) != 0;
    }

    /** Experiencia de maestría acumulada en un hechizo. */
    public int masteryXp(Spell spell) {
        return mastery.getOrDefault(spell.id(), 0);
    }

    public MagicState withMastery(Spell spell, int xp) {
        Map<String, Integer> map = new HashMap<>(mastery);
        map.put(spell.id(), xp);
        return new MagicState(this.spell, compression, toggles, points, this.xp, skills, learned, map, stability, weave, woven, elements, affinity);
    }

    public MagicState withStability(int stability) {
        return new MagicState(spell, compression, toggles, points, xp, skills, learned, mastery, stability, weave, woven, elements, affinity);
    }

    /** Elige un hechizo tejido (-1 = volver a los hechizos normales). */
    public MagicState withWeave(int weave) {
        return new MagicState(spell, compression, toggles, points, xp, skills, learned, mastery, stability, weave, woven, elements, affinity);
    }

    /** Piezas del hechizo tejido de un espacio (vacío si no hay). */
    public List<MagicState.Spell> woven(int slot) {
        if (slot < 0 || slot >= woven.size()) return List.of();
        List<MagicState.Spell> parts = new ArrayList<>();
        for (String id : woven.get(slot)) {
            for (Spell sp : Spell.values()) if (sp.id().equals(id)) parts.add(sp);
        }
        return parts;
    }

    /** Elementos del hechizo tejido de un espacio. */
    public List<Element> wovenElements(int slot) {
        if (slot < 0 || slot >= woven.size()) return List.of();
        List<Element> parts = new ArrayList<>();
        for (String id : woven.get(slot)) {
            if (id.startsWith("el:") && Element.byId(id.substring(3)) != null) parts.add(Element.byId(id.substring(3)));
        }
        return parts;
    }

    /** Piezas en total (hechizos + elementos). */
    public int wovenSize(int slot) {
        return woven(slot).size() + wovenElements(slot).size();
    }

    public boolean knows(Element element) {
        return (elements & element.bit()) != 0 || affinity == element.ordinal();
    }

    public Element affinityElement() {
        return affinity >= 0 && affinity < Element.values().length ? Element.values()[affinity] : null;
    }

    public MagicState withElement(Element element) {
        return new MagicState(spell, compression, toggles, points, xp, skills, learned, mastery, stability, weave, woven, elements | element.bit(), affinity);
    }

    public MagicState withAffinity(Element element) {
        return new MagicState(spell, compression, toggles, points, xp, skills, learned, mastery, stability, weave, woven, elements | element.bit(), element.ordinal());
    }

    /** Experiencia de maestría de un elemento. */
    public int masteryXp(Element element) {
        return mastery.getOrDefault(element.key(), 0);
    }

    public MagicState withMastery(String key, int xp) {
        Map<String, Integer> map = new HashMap<>(mastery);
        map.put(key, xp);
        return new MagicState(this.spell, compression, toggles, points, this.xp, skills, learned, map, stability, weave, woven, elements, affinity);
    }

    public MagicState withWoven(int slot, List<Spell> parts) {
        return withWoven(slot, parts, List.of());
    }

    public MagicState withWoven(int slot, List<Spell> parts, List<Element> elementParts) {
        List<List<String>> list = new ArrayList<>(woven);
        while (list.size() <= slot) list.add(List.of());
        List<String> ids = new ArrayList<>(parts.stream().map(Spell::id).toList());
        for (Element e : elementParts) ids.add(e.key());
        list.set(slot, ids);
        return new MagicState(spell, compression, toggles, points, xp, skills, learned, mastery, stability,
                ids.isEmpty() && weave == slot ? -1 : weave, list, elements, affinity);
    }

    public boolean on(Spell spell) {
        return (toggles & spell.bit()) != 0;
    }

    public MagicState withSpell(int value) {
        return new MagicState(value, compression, toggles, points, xp, skills, learned, mastery, stability, -1, woven, elements, affinity);
    }

    public MagicState withCompression(int value) {
        return new MagicState(spell, value, toggles, points, xp, skills, learned, mastery, stability, weave, woven, elements, affinity);
    }

    public MagicState withToggle(Spell spell, boolean active) {
        int t = active ? toggles | spell.bit() : toggles & ~spell.bit();
        return new MagicState(this.spell, compression, t, points, xp, skills, learned, mastery, stability, weave, woven, elements, affinity);
    }

    public MagicState withPoints(int points, int xp) {
        return new MagicState(spell, compression, toggles, points, xp, skills, learned, mastery, stability, weave, woven, elements, affinity);
    }

    public MagicState withSkill(Upgrade upgrade, int level) {
        Map<String, Integer> map = new HashMap<>(skills);
        map.put(upgrade.id(), level);
        return new MagicState(spell, compression, toggles, points, xp, map, learned, mastery, stability, weave, woven, elements, affinity);
    }

    /**
     * Escuelas de magia. Cada grimorio pertenece a una; la de sangre no sale en grimorios (se
     * aprende bebiendo la Sangre de Crimson). Para agregar una escuela nueva basta con sumarla
     * aquí, asignarle hechizos y registrar sus grimorios en {@link Grimoires}.
     */
    public enum School {
        SHADOW("shadow", 0x8A3BFF),
        SLIME("slime", 0x5ACB4A),
        MANA("mana", 0x5FE6FF),
        BLOOD("blood", 0xC0001E);

        private final String id;
        private final int color;

        School(String id, int color) {
            this.id = id;
            this.color = color;
        }

        public String id() {
            return id;
        }

        public int color() {
            return color;
        }
    }

    /** Nivel del hechizo: los básicos salen en grimorios comunes; los avanzados, en raros. */
    public enum Tier { BASIC, ADVANCED }

    /** Hechizos: los de "toggle" se mantienen activos y gastan poder mientras duran. */
    public enum Spell {
        SHADOW_STEP("shadow_step", 15, false, School.SHADOW, Tier.BASIC),
        PROJECTION("projection", 30, false, School.MANA, Tier.BASIC),
        COUNTER("counter", 10, false, School.SHADOW, Tier.BASIC),
        SLIME_PLATFORM("slime_platform", 10, false, School.SLIME, Tier.BASIC),
        MANA_SENSE("mana_sense", 20, false, School.MANA, Tier.BASIC),
        SLIME_FORGE("slime_forge", 0, false, School.SLIME, Tier.BASIC),
        SUMMON_GARDEN("summon_garden", 25, false, School.SHADOW, Tier.ADVANCED),
        SLIME_ARMOR("slime_armor", 0, true, School.SLIME, Tier.BASIC),
        SHADOW_STEALTH("shadow_stealth", 10, true, School.SHADOW, Tier.BASIC),
        CONCEAL("conceal", 0, true, School.MANA, Tier.BASIC),
        AWAKENING("awakening", 0, true, School.MANA, Tier.ADVANCED),
        OVERLOAD("overload", 0, true, School.MANA, Tier.ADVANCED),
        // Magia de sangre (se aprende bebiendo la Sangre de Crimson).
        BLOOD_LANCE("blood_lance", 25, false, School.BLOOD, Tier.BASIC),
        BAT_FORM("bat_form", 30, false, School.BLOOD, Tier.ADVANCED),
        BLOOD_DRAIN("blood_drain", 10, true, School.BLOOD, Tier.BASIC),
        // Modo Shadow (requiere el traje de slime completo).
        SHADOW_MODE("shadow_mode", 20, true, School.SHADOW, Tier.ADVANCED),
        // Vuelo: sostenido, gasta poder mientras está activo (más si vuelas que si flotas).
        FLIGHT("flight", 20, true, School.SLIME, Tier.ADVANCED);

        private final String id;
        private final int cost;
        private final boolean toggle;
        private final School school;
        private final Tier tier;

        Spell(String id, int cost, boolean toggle, School school, Tier tier) {
            this.id = id;
            this.cost = cost;
            this.toggle = toggle;
            this.school = school;
            this.tier = tier;
        }

        public School school() {
            return school;
        }

        public Tier tier() {
            return tier;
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
            return school == School.BLOOD;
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
