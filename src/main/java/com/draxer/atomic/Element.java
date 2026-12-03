package com.draxer.atomic;

import net.minecraft.util.RandomSource;

/**
 * Naturalezas elementales de la magia: los 5 clásicos (fuego, agua, tierra, viento y rayo) y sombra,
 * luz, slime, veneno, wither, vacío, gravedad y éter (energía pura). Se usan como piezas del Telar de hechizos.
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
    AETHER("aether", 0x9FF8FF, "minecraft:cyan_stained_glass", 1);

    /** Valor base de una pieza elemental en el Telar. */
    public static final int COST = 12;

    private final String id;
    private final int color;
    private final String glass;
    private final int weight;

    Element(String id, int color, String glass, int weight) {
        this.id = id;
        this.color = color;
        this.glass = glass;
        this.weight = weight;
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
