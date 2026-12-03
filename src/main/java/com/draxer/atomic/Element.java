package com.draxer.atomic;

import net.minecraft.util.RandomSource;

/**
 * Naturalezas elementales de la magia: los 5 clásicos (fuego, agua, tierra, viento y rayo) y sombra,
 * luz, slime, veneno, wither, vacío, gravedad y éter (energía pura). Además, 6 fusiones (hielo, naturaleza,
 * metal, sonido, tiempo y caos) que se descubren tejiendo juntos sus dos elementos. Se usan como piezas del Telar de hechizos.
 * Cada jugador nace con una afinidad (más fuerte en ese elemento); el resto se aprende con grimorios.
 */
public enum Element {
    FIRE("fire", 0xFF6A1A, "minecraft:orange_stained_glass", 3),
    WATER("water", 0x2A7AFF, "minecraft:blue_stained_glass", 3),
    EARTH("earth", 0x8A5A2A, "minecraft:brown_stained_glass", 3),
    WIND("wind", 0xC8F0E8, "minecraft:light_gray_stained_glass", 3),
    LIGHTNING("lightning", 0xFFE040, "minecraft:yellow_stained_glass", 3),
    SHADOW("shadow", 0x6A3AA0, "minecraft:black_stained_glass", 2),
    LIGHT("light", 0xFFF4C0, "minecraft:white_stained_glass", 2),
    SLIME("slime", 0x5ACB4A, "minecraft:lime_stained_glass", 2),
    POISON("poison", 0x7ACB2A, "minecraft:green_stained_glass", 2),
    WITHER("wither", 0x5A5A5A, "minecraft:gray_stained_glass", 1),
    VOID("void", 0x8A3BFF, "minecraft:purple_stained_glass", 1),
    GRAVITY("gravity", 0xC050C0, "minecraft:magenta_stained_glass", 1),
    /** Éter: la energía en estado puro. Ignora resistencias, disipa los efectos del enemigo y devuelve poder. */
    AETHER("aether", 0x9FF8FF, "minecraft:cyan_stained_glass", 1),

    // ---- Fusiones: se descubren tejiendo juntos sus dos elementos con maestría 5 en ambos.
    /** Hielo = agua + viento: congela. */
    ICE("ice", 0xA8E8FF, "minecraft:packed_ice", WATER, WIND),
    /** Naturaleza = tierra + luz: raíces que atrapan y te curan. */
    NATURE("nature", 0x4CAF50, "minecraft:azalea_leaves", EARTH, LIGHT),
    /** Metal = tierra + rayo: magnetismo, atraviesa armaduras. */
    METAL("metal", 0xB8C0C8, "minecraft:iron_block", EARTH, LIGHTNING),
    /** Sonido = viento + tierra: la vibración aturde y rebota. */
    SOUND("sound", 0xF0D8FF, "minecraft:amethyst_block", WIND, EARTH),
    /** Tiempo = éter + gravedad: detiene al enemigo y te acelera. */
    TIME("time", 0xE0C050, "minecraft:gold_block", AETHER, GRAVITY),
    /** Caos = éter + sombra: cada golpe es un elemento al azar, con daño impredecible. */
    CHAOS("chaos", 0xE040A0, "minecraft:crying_obsidian", AETHER, SHADOW);

    /** Valor base de una pieza elemental en el Telar. */
    public static final int COST = 12;

    private final String id;
    private final int color;
    private final String glass;
    private final int weight;
    private final Element a;
    private final Element b;

    Element(String id, int color, String glass, int weight) {
        this.id = id;
        this.color = color;
        this.glass = glass;
        this.weight = weight;
        this.a = null;
        this.b = null;
    }

    /** Elemento fusionado: nace de juntar {@code a} y {@code b}. */
    Element(String id, int color, String glass, Element a, Element b) {
        this.id = id;
        this.color = color;
        this.glass = glass;
        this.weight = 0;
        this.a = a;
        this.b = b;
    }

    /** ¿Es una fusión de dos elementos? */
    public boolean fused() {
        return a != null;
    }

    public Element fusionA() {
        return a;
    }

    public Element fusionB() {
        return b;
    }

    /** Maestría que piden los dos elementos para descubrir una fusión. */
    public static final int FUSION_LEVEL = 5;

    /** Valor de una pieza fusionada en el Telar. */
    public static final int FUSED_COST = 18;

    public int cost() {
        return fused() ? FUSED_COST : COST;
    }

    public String id() {
        return id;
    }

    public int color() {
        return color;
    }

    /** Bloque del haz en 3D. */
    public String glass() {
        return glass;
    }

    /** Clave en el mapa de maestría (comparte la de los hechizos). */
    public String key() {
        return "el:" + id;
    }

    public int bit() {
        return 1 << ordinal();
    }

    public static Element byId(String id) {
        for (Element e : values()) if (e.id.equals(id)) return e;
        return null;
    }

    /** Afinidad al nacer: los clásicos son más comunes; wither, vacío y gravedad, raros. */
    public static Element randomAffinity(RandomSource random) {
        int total = 0;
        for (Element e : values()) total += e.weight;
        int roll = random.nextInt(total);
        for (Element e : values()) {
            roll -= e.weight;
            if (roll < 0) return e;
        }
        return FIRE;
    }
}
