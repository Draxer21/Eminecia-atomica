package com.draxer.atomic;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Opciones del servidor (world/serverconfig/draxatomic-server.toml). */
public final class AtomicConfig {
    private AtomicConfig() {}

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    static { BUILDER.push("mana"); }
    private static final ModConfigSpec.IntValue MAX_MANA = BUILDER
            .comment("Poder mágico máximo.")
            .defineInRange("maxMana", 100, 10, 10000);
    private static final ModConfigSpec.IntValue MANA_REGEN = BUILDER
            .comment("Poder mágico que se recupera por segundo.")
            .defineInRange("manaRegenPerSecond", 4, 0, 1000);

    static { BUILDER.pop().push("whip"); }
    private static final ModConfigSpec.IntValue WHIP_COST = BUILDER
            .comment("Costo del Látigo de slime.").defineInRange("cost", 8, 0, 10000);
    private static final ModConfigSpec.DoubleValue WHIP_DAMAGE = BUILDER
            .comment("Daño del Látigo a cada objetivo en la línea.").defineInRange("damage", 12.0, 0.0, 1000.0);
    private static final ModConfigSpec.IntValue WHIP_RANGE = BUILDER
            .comment("Alcance del Látigo en bloques.").defineInRange("range", 10, 3, 32);

    static { BUILDER.pop().push("dash"); }
    private static final ModConfigSpec.IntValue DASH_COST = BUILDER
            .comment("Costo del Corte instantáneo.").defineInRange("cost", 20, 0, 10000);
    private static final ModConfigSpec.DoubleValue DASH_DAMAGE = BUILDER
            .comment("Daño a todo lo que atraviesas.").defineInRange("damage", 16.0, 0.0, 1000.0);
    private static final ModConfigSpec.IntValue DASH_DISTANCE = BUILDER
            .comment("Distancia del Corte en bloques.").defineInRange("distance", 8, 2, 24);

    static { BUILDER.pop().push("blade_rain"); }
    private static final ModConfigSpec.IntValue RAIN_COST = BUILDER
            .comment("Costo de la Lluvia de cuchillas.").defineInRange("cost", 35, 0, 10000);
    private static final ModConfigSpec.DoubleValue RAIN_DAMAGE = BUILDER
            .comment("Daño de cada oleada de cuchillas (6 oleadas).").defineInRange("damage", 6.0, 0.0, 1000.0);
    private static final ModConfigSpec.IntValue RAIN_RADIUS = BUILDER
            .comment("Radio del área de la lluvia.").defineInRange("radius", 5, 2, 16);

    static { BUILDER.pop().push("atomic"); }
    private static final ModConfigSpec.IntValue ATOMIC_COST = BUILDER
            .comment("Poder mágico que consume el Atomic. Con el valor por defecto necesitas la barra llena.")
            .defineInRange("cost", 100, 0, 10000);
    private static final ModConfigSpec.IntValue RADIUS = BUILDER
            .comment("Radio de la explosión en bloques. Radios grandes tardan unos segundos en tallar el cráter.")
            .defineInRange("radius", 48, 4, 128);
    private static final ModConfigSpec.DoubleValue DAMAGE = BUILDER
            .comment("Daño en el centro de la explosión (baja hasta la mitad en el borde). Ignora armadura.")
            .defineInRange("damage", 150.0, 0.0, 10000.0);
    private static final ModConfigSpec.BooleanValue DESTROY_BLOCKS = BUILDER
            .comment("Si es true, la explosión borra el terreno dentro del radio.")
            .define("destroyBlocks", true);
    private static final ModConfigSpec.BooleanValue PROTECT_CONTAINERS = BUILDER
            .comment("Si es true, cofres, hornos y cualquier bloque con contenido sobreviven a la explosión.")
            .define("protectContainers", true);
    private static final ModConfigSpec.DoubleValue CHARGE_SECONDS = BUILDER
            .comment("Segundos que hay que mantener clic derecho para cargar el ataque.")
            .defineInRange("chargeSeconds", 1.5, 0.5, 10.0);
    private static final ModConfigSpec.IntValue COOLDOWN_SECONDS = BUILDER
            .comment("Enfriamiento de la espada tras el Atomic, en segundos.")
            .defineInRange("cooldownSeconds", 10, 0, 3600);
    static { BUILDER.pop().push("all_range_atomic"); }
    private static final ModConfigSpec.IntValue AR_COST = BUILDER
            .comment("Sin uso: el All-Range se paga con poder comprimido.").defineInRange("cost", 140, 0, 10000);
    private static final ModConfigSpec.IntValue AR_RADIUS = BUILDER
            .comment("Radio base (con 1 nivel de compresión: x1,35; cada nivel más suma 0,35).").defineInRange("radius", 64, 8, 160);
    private static final ModConfigSpec.IntValue AR_TARGETS = BUILDER
            .comment("Máximo de enemigos marcados.").defineInRange("maxTargets", 24, 1, 200);
    private static final ModConfigSpec.IntValue AR_BLAST = BUILDER
            .comment("Radio de cada explosión pequeña.").defineInRange("blastRadius", 4, 2, 16);
    private static final ModConfigSpec.DoubleValue AR_DAMAGE = BUILDER
            .comment("Daño de cada explosión pequeña.").defineInRange("damage", 60.0, 0.0, 10000.0);
    private static final ModConfigSpec.BooleanValue AR_BREAK = BUILDER
            .comment("Si las explosiones pequeñas rompen el terreno.").define("destroyBlocks", false);
    private static final ModConfigSpec.DoubleValue AR_FINAL_DAMAGE = BUILDER
            .comment("Daño de la explosión final (se multiplica por la compresión).").defineInRange("finalDamage", 80.0, 0.0, 100000.0);
    private static final ModConfigSpec.BooleanValue AR_FINAL_BREAK = BUILDER
            .comment("Si la explosión final del All-Range borra el terreno (como el Santuario).").define("finalDestroysBlocks", true);
    private static final ModConfigSpec.BooleanValue AR_WAVE = BUILDER
            .comment("Si el All-Range empuja el agua cercana hacia fuera y provoca una inundación.").define("waterWave", true);
    private static final ModConfigSpec.IntValue AR_WAVE_MAX = BUILDER
            .comment("Máximo de bloques de agua que coloca la ola.").defineInRange("waterWaveMaxBlocks", 24000, 0, 200000);

    static { BUILDER.pop().push("recovery_atomic"); }
    private static final ModConfigSpec.IntValue REC_COST = BUILDER
            .comment("Costo del Recovery Atomic.").defineInRange("cost", 60, 0, 10000);
    private static final ModConfigSpec.IntValue REC_RADIUS = BUILDER
            .comment("Radio de curación.").defineInRange("radius", 32, 4, 96);

    static { BUILDER.pop().push("cities"); }
    private static final ModConfigSpec.BooleanValue CITIES = BUILDER
            .comment("Si es true, las capitales de Midgar y Oriana se construyen en el mundo.")
            .define("enabled", true);
    private static final ModConfigSpec.IntValue MIDGAR_SPACING = BUILDER
            .comment("Tamaño de la región de cada Midgar (256x256): una posible ciudad cada N bloques. Mínimo 800.")
            .defineInRange("midgarSpacing", 2400, 800, 100000);
    private static final ModConfigSpec.IntValue ORIANA_SPACING = BUILDER
            .comment("Tamaño de la región de cada Oriana (128x128): una posible ciudad cada N bloques. Mínimo 600.")
            .defineInRange("orianaSpacing", 1800, 600, 100000);
    private static final ModConfigSpec.IntValue SANCTUARY_SPACING = BUILDER
            .comment("Tamaño de la región de cada Santuario (64x64, absorbe el poder mágico): uno cada N bloques. Mínimo 500.")
            .defineInRange("sanctuarySpacing", 1600, 500, 100000);
    private static final ModConfigSpec.IntValue LAWLESS_SPACING = BUILDER
            .comment("Tamaño de la región de cada Ciudad sin Ley (128x128): una cada N bloques. Mínimo 600.")
            .defineInRange("lawlessSpacing", 2200, 600, 100000);
    private static final ModConfigSpec.IntValue CULT_BASE_SPACING = BUILDER
            .comment("Tamaño de la región de cada Base del Culto (64x64, con la Quimera Alfa): una cada N bloques. Mínimo 500.")
            .defineInRange("cultBaseSpacing", 1400, 500, 100000);

    static { BUILDER.pop().push("monsters"); }
    private static final ModConfigSpec.BooleanValue MONSTERS = BUILDER
            .comment("Si es true, aparecen los monstruos nuevos (sabuesos, murciélagos de sangre, bestias de sombra, gólems de limo, poseídos, bandidos...).")
            .define("enabled", true);
    private static final ModConfigSpec.DoubleValue MONSTER_CHANCE = BUILDER
            .comment("Probabilidad (cada 20 s, por jugador) de que aparezca un grupo de monstruos.")
            .defineInRange("chance", 0.2, 0.0, 1.0);
    private static final ModConfigSpec.DoubleValue WRAITH_CHANCE = BUILDER
            .comment("Probabilidad de que un Atomic grande atraiga Espectros de maná.")
            .defineInRange("wraithChance", 0.35, 0.0, 1.0);

    static { BUILDER.pop().push("diablos_cult"); }
    private static final ModConfigSpec.BooleanValue CULT_PATROLS = BUILDER
            .comment("Si es true, patrullas del Culto de Diablos aparecen de noche cerca de los jugadores.")
            .define("patrols", true);
    private static final ModConfigSpec.DoubleValue PATROL_CHANCE = BUILDER
            .comment("Probabilidad (cada 30 s de noche, por jugador) de que aparezca una patrulla.")
            .defineInRange("patrolChance", 0.25, 0.0, 1.0);

    private static final ModConfigSpec.BooleanValue CITY_RAIDS = BUILDER
            .comment("Si es true, el Culto ataca a veces Midgar u Oriana mientras hay jugadores dentro.")
            .define("cityRaids", true);
    private static final ModConfigSpec.DoubleValue RAID_CHANCE = BUILDER
            .comment("Probabilidad, cada 5 minutos y por jugador dentro de una capital, de que empiece un ataque.")
            .defineInRange("raidChance", 0.25, 0.0, 1.0);

    private static final ModConfigSpec.DoubleValue XP_MULTIPLIER = BUILDER
            .comment("Multiplicador de toda la experiencia mágica que se gana (1 = normal, 2 = el doble de rápido).")
            .defineInRange("magicXpMultiplier", 1.0, 0.1, 20.0);
    private static final ModConfigSpec.DoubleValue MASTERY_MULTIPLIER = BUILDER
            .comment("Multiplicador de la experiencia de maestría de cada hechizo (1 = normal).")
            .defineInRange("masteryMultiplier", 1.0, 0.1, 20.0);
    private static final ModConfigSpec.IntValue MASTERY_CAP = BUILDER
            .comment("Máximo de experiencia de maestría que un hechizo puede ganar por minuto (evita entrenar sin parar contra lo mismo).")
            .defineInRange("masteryPerMinute", 80, 10, 10000);
    private static final ModConfigSpec.BooleanValue STARTER_GRIMOIRE = BUILDER
            .comment("Si es true, los jugadores nuevos reciben un grimorio al entrar por primera vez (empiezan sin hechizos).")
            .define("starterGrimoire", true);
    private static final ModConfigSpec.DoubleValue GRIMOIRE_DROPS = BUILDER
            .comment("Multiplicador de la probabilidad de que los enemigos suelten grimorios.")
            .defineInRange("grimoireDropMultiplier", 1.0, 0.0, 20.0);

    static { BUILDER.pop().push("vampires"); }
    private static final ModConfigSpec.BooleanValue VAMPIRES = BUILDER
            .comment("Si es true, aparecen siervos vampiro de noche cerca de los jugadores.")
            .define("nightServants", true);
    private static final ModConfigSpec.DoubleValue VAMPIRE_CHANCE = BUILDER
            .comment("Probabilidad (cada ~40 s de noche, por jugador) de que aparezca un grupo de siervos.")
            .defineInRange("servantChance", 0.2, 0.0, 1.0);

    static { BUILDER.pop().push("elemental_terrain"); }
    private static final ModConfigSpec.BooleanValue TERRAIN = BUILDER
            .comment("Si es true, las artes, los tejidos y las reacciones elementales cambian el terreno donde caen.",
                    "Lo que construyen o borran (muros, púas, grietas del vacío, cráteres...) vuelve solo a como estaba.")
            .define("enabled", true);
    private static final ModConfigSpec.BooleanValue TERRAIN_PERMANENT = BUILDER
            .comment("Si es true, se permiten los cambios permanentes: prender fuego, cortar o marchitar plantas,",
                    "hacer crecer cultivos, vitrificar arena y resquebrajar piedra.")
            .define("permanentChanges", true);
    private static final ModConfigSpec.BooleanValue TERRAIN_CITIES = BUILDER
            .comment("Si es true, los cambios permanentes también ocurren dentro de las ciudades del mod (por defecto, solo los temporales).")
            .define("permanentInCities", false);

    static { BUILDER.pop().push("mana_world"); }
    private static final ModConfigSpec.BooleanValue MANA_WORLD = BUILDER
            .comment("Si es true, el mundo tiene maná: líneas ley y nodos (más recarga), zonas que se agotan al gastar mucho,",
                    "y el clima, la hora, la luna y el bioma cambian la fuerza de cada elemento.")
            .define("enabled", true);
    private static final ModConfigSpec.BooleanValue MAGIC_CIRCLES = BUILDER
            .comment("Si es true, cada hechizo dibuja su círculo mágico al lanzarse.")
            .define("magicCircles", true);
    static { BUILDER.pop(); }

    public static final ModConfigSpec SPEC = BUILDER.build();

    private static boolean loaded() {
        return SPEC.isLoaded();
    }

    public static int maxMana() { return loaded() ? MAX_MANA.getAsInt() : 100; }
    public static int manaRegenPerSecond() { return loaded() ? MANA_REGEN.getAsInt() : 4; }

    public static int whipCost() { return loaded() ? WHIP_COST.getAsInt() : 8; }
    public static float whipDamage() { return loaded() ? WHIP_DAMAGE.get().floatValue() : 12.0F; }
    public static int whipRange() { return loaded() ? WHIP_RANGE.getAsInt() : 10; }

    public static int dashCost() { return loaded() ? DASH_COST.getAsInt() : 20; }
    public static float dashDamage() { return loaded() ? DASH_DAMAGE.get().floatValue() : 16.0F; }
    public static int dashDistance() { return loaded() ? DASH_DISTANCE.getAsInt() : 8; }

    public static int rainCost() { return loaded() ? RAIN_COST.getAsInt() : 35; }
    public static float rainDamage() { return loaded() ? RAIN_DAMAGE.get().floatValue() : 6.0F; }
    public static int rainRadius() { return loaded() ? RAIN_RADIUS.getAsInt() : 5; }

    public static int allRangeCost() { return loaded() ? AR_COST.getAsInt() : 140; }
    public static int allRangeRadius() { return loaded() ? AR_RADIUS.getAsInt() : 64; }
    public static int allRangeMaxTargets() { return loaded() ? AR_TARGETS.getAsInt() : 24; }
    public static int allRangeBlastRadius() { return loaded() ? AR_BLAST.getAsInt() : 4; }
    public static float allRangeDamage() { return loaded() ? AR_DAMAGE.get().floatValue() : 60.0F; }
    public static boolean allRangeBreaksBlocks() { return loaded() && AR_BREAK.getAsBoolean(); }
    public static float allRangeFinalDamage() { return loaded() ? AR_FINAL_DAMAGE.get().floatValue() : 80.0F; }
    public static boolean allRangeFinalBreaks() { return !loaded() || AR_FINAL_BREAK.getAsBoolean(); }
    public static boolean allRangeWave() { return !loaded() || AR_WAVE.getAsBoolean(); }
    public static int allRangeWaveMax() { return loaded() ? AR_WAVE_MAX.getAsInt() : 24000; }
    public static int recoveryCost() { return loaded() ? REC_COST.getAsInt() : 60; }
    public static int recoveryRadius() { return loaded() ? REC_RADIUS.getAsInt() : 32; }

    public static boolean cities() { return !loaded() || CITIES.getAsBoolean(); }
    public static int midgarSpacing() { return loaded() ? MIDGAR_SPACING.getAsInt() : 2400; }
    public static int orianaSpacing() { return loaded() ? ORIANA_SPACING.getAsInt() : 1800; }
    public static int sanctuarySpacing() { return loaded() ? SANCTUARY_SPACING.getAsInt() : 1600; }
    public static int lawlessSpacing() { return loaded() ? LAWLESS_SPACING.getAsInt() : 2200; }
    public static int cultBaseSpacing() { return loaded() ? CULT_BASE_SPACING.getAsInt() : 1400; }
    public static boolean monsters() { return !loaded() || MONSTERS.getAsBoolean(); }
    public static float monsterChance() { return loaded() ? MONSTER_CHANCE.get().floatValue() : 0.2F; }
    public static float wraithChance() { return loaded() ? WRAITH_CHANCE.get().floatValue() : 0.35F; }

    public static boolean cultPatrols() { return !loaded() || CULT_PATROLS.getAsBoolean(); }
    public static float patrolChance() { return loaded() ? PATROL_CHANCE.get().floatValue() : 0.25F; }
    public static float masteryMultiplier() { return loaded() ? MASTERY_MULTIPLIER.get().floatValue() : 1.0F; }
    public static int masteryPerMinute() { return loaded() ? MASTERY_CAP.getAsInt() : 80; }
    public static boolean starterGrimoire() { return !loaded() || STARTER_GRIMOIRE.getAsBoolean(); }
    public static float grimoireDrops() { return loaded() ? GRIMOIRE_DROPS.get().floatValue() : 1.0F; }
    public static float xpMultiplier() { return loaded() ? XP_MULTIPLIER.get().floatValue() : 1.0F; }
    public static boolean cityRaids() { return !loaded() || CITY_RAIDS.getAsBoolean(); }
    public static float raidChance() { return loaded() ? RAID_CHANCE.get().floatValue() : 0.25F; }
    public static boolean vampires() { return !loaded() || VAMPIRES.getAsBoolean(); }
    public static float vampireChance() { return loaded() ? VAMPIRE_CHANCE.get().floatValue() : 0.2F; }

    public static boolean manaWorld() { return !loaded() || MANA_WORLD.getAsBoolean(); }
    public static boolean magicCircles() { return !loaded() || MAGIC_CIRCLES.getAsBoolean(); }
    public static boolean terrain() { return !loaded() || TERRAIN.getAsBoolean(); }
    public static boolean terrainPermanent() { return !loaded() || TERRAIN_PERMANENT.getAsBoolean(); }
    public static boolean terrainInCities() { return loaded() && TERRAIN_CITIES.getAsBoolean(); }

    public static int atomicCost() { return loaded() ? ATOMIC_COST.getAsInt() : 100; }
    public static int radius() { return loaded() ? RADIUS.getAsInt() : 48; }
    public static float damage() { return loaded() ? DAMAGE.get().floatValue() : 150.0F; }
    public static boolean destroyBlocks() { return !loaded() || DESTROY_BLOCKS.getAsBoolean(); }
    public static boolean protectContainers() { return !loaded() || PROTECT_CONTAINERS.getAsBoolean(); }
    public static int chargeTicks() { return loaded() ? (int) Math.round(CHARGE_SECONDS.get() * 20) : 30; }
    public static int cooldownTicks() { return loaded() ? COOLDOWN_SECONDS.getAsInt() * 20 : 200; }
}
