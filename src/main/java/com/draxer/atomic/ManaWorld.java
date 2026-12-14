package com.draxer.atomic;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * El maná del mundo. El poder no sale de la nada: cada lugar tiene una <b>densidad</b> de maná que
 * cambia la recarga, la compresión y la fuerza de los elementos.
 *
 * <ul>
 *   <li><b>Líneas ley</b>: ríos de maná invisibles que cruzan el mundo en una red ondulada (una cada
 *   {@value #SPACING} bloques en cada eje). Sobre ellas la recarga sube.</li>
 *   <li><b>Nodos</b>: donde dos líneas se cruzan. Recarga triple, compresión rápida y una columna de
 *   luz que se ve de lejos.</li>
 *   <li><b>Zonas agotadas</b>: gastar mucho poder en un mismo lugar lo seca unos minutos.</li>
 *   <li><b>Clima, hora, luna y bioma</b>: la lluvia potencia el agua y el rayo, la noche la sombra,
 *   la luna llena todo, el Nether el fuego...</li>
 * </ul>
 */
@EventBusSubscriber(modid = DraxAtomic.MOD_ID)
public final class ManaWorld {
    private ManaWorld() {}

    /** Distancia entre líneas ley paralelas. */
    public static final int SPACING = 384;
    /** Ancho (a cada lado) de una línea ley. */
    private static final double LEY_WIDTH = 5.0;
    /** Radio de un nodo. */
    private static final double NODE_RADIUS = 10.0;

    // ================================================================ red de líneas ley

    private static long seed(ServerLevel level) {
        return level.getSeed() ^ 0x5EED_1EAFL;
    }

    private static int offsetX(ServerLevel level) {
        return (int) Math.floorMod(seed(level) * 31L, (long) SPACING);
    }

    private static int offsetZ(ServerLevel level) {
        return (int) Math.floorMod(seed(level) * 131L + 7, (long) SPACING);
    }

    /** Z de la línea ley «horizontal» número {@code k} a la altura {@code x} (ondula de a poco). */
    private static double lineZ(ServerLevel level, int k, double x) {
        return (double) k * SPACING + offsetZ(level) + 22 * Math.sin(x / 71.0 + k * 1.7) + 9 * Math.sin(x / 23.0 + k);
    }

    /** X de la línea ley «vertical» número {@code m} a la altura {@code z}. */
    private static double lineX(ServerLevel level, int m, double z) {
        return (double) m * SPACING + offsetX(level) + 22 * Math.sin(z / 67.0 + m * 2.3) + 9 * Math.sin(z / 29.0 + m);
    }

    /** Distancia a la línea ley más cercana. */
    static double leyDistance(ServerLevel level, double x, double z) {
        int k = (int) Math.round((z - offsetZ(level)) / SPACING);
        int m = (int) Math.round((x - offsetX(level)) / SPACING);
        double dz = Math.abs(z - lineZ(level, k, x));
        double dx = Math.abs(x - lineX(level, m, z));
        return Math.min(dx, dz);
    }

    /** Centro (x, z) del nodo más cercano: el cruce de las dos líneas más próximas. */
    static Vec3 nearestNode(ServerLevel level, double x, double z) {
        int k = (int) Math.round((z - offsetZ(level)) / SPACING);
        int m = (int) Math.round((x - offsetX(level)) / SPACING);
        double nz = (double) k * SPACING + offsetZ(level);
        double nx = lineX(level, m, nz);
        nz = lineZ(level, k, nx);
        nx = lineX(level, m, nz);
        return new Vec3(nx, 0, nz);
    }

    /** Solo el mundo normal y el End tienen red de líneas (el Nether es un caos de maná). */
    private static boolean hasLeyLines(ServerLevel level) {
        return level.dimension() != Level.NETHER;
    }

    // ================================================================ densidad

    /** Lugar que importa para la magia en una posición. */
    public enum Place { PLAIN, LEY_LINE, NODE, DEPLETED }

    public static Place place(ServerLevel level, BlockPos pos) {
        if (debt(level, pos) >= 1.5F) return Place.DEPLETED;
        if (!hasLeyLines(level)) return Place.PLAIN;
        Vec3 node = nearestNode(level, pos.getX() + 0.5, pos.getZ() + 0.5);
        double dn = Math.hypot(node.x - pos.getX() - 0.5, node.z - pos.getZ() - 0.5);
        if (dn <= NODE_RADIUS) return Place.NODE;
        if (leyDistance(level, pos.getX() + 0.5, pos.getZ() + 0.5) <= LEY_WIDTH) return Place.LEY_LINE;
        return Place.PLAIN;
    }

    /** Densidad de maná: 1 es lo normal, 3 un nodo, menos de 0,5 una zona agotada. */
    public static float density(ServerLevel level, BlockPos pos) {
        if (!AtomicConfig.manaWorld()) return 1.0F;
        float d = level.dimension() == Level.END ? 1.3F : level.dimension() == Level.NETHER ? 0.85F : 1.0F;
        d *= biome(level.getBiome(pos));
        if (hasLeyLines(level)) {
            Vec3 node = nearestNode(level, pos.getX() + 0.5, pos.getZ() + 0.5);
            double dn = Math.hypot(node.x - pos.getX() - 0.5, node.z - pos.getZ() - 0.5);
            if (dn <= NODE_RADIUS) {
                d = Math.max(d, 3.0F);
            } else {
                double dl = leyDistance(level, pos.getX() + 0.5, pos.getZ() + 0.5);
                if (dl <= LEY_WIDTH) d += (float) (0.8 * (1.0 - dl / LEY_WIDTH)) + 0.4F;
            }
        }
        return d / (1.0F + debt(level, pos));
    }

    public static float density(ServerPlayer player) {
        return density((ServerLevel) player.level(), player.blockPosition());
    }

    private static float biome(Holder<Biome> b) {
        if (b.is(Biomes.MUSHROOM_FIELDS)) return 1.6F;
        if (b.is(Biomes.DEEP_DARK)) return 1.5F;
        if (b.is(Biomes.CHERRY_GROVE) || b.is(Biomes.FLOWER_FOREST) || b.is(Biomes.LUSH_CAVES)) return 1.3F;
        if (b.is(Biomes.SWAMP) || b.is(Biomes.MANGROVE_SWAMP) || b.is(Biomes.DARK_FOREST)) return 1.15F;
        if (b.is(Biomes.DESERT) || b.is(Biomes.BADLANDS) || b.is(Biomes.ERODED_BADLANDS)) return 0.8F;
        return 1.0F;
    }

    // ================================================================ agotamiento

    /** Deuda de maná por chunk: lo que se gastó ahí hace poco. */
    private static final Map<String, Float> DEBT = new HashMap<>();

    private static String key(ServerLevel level, BlockPos pos) {
        return level.dimension() + "|" + (pos.getX() >> 4) + "," + (pos.getZ() >> 4);
    }

    private static float debt(ServerLevel level, BlockPos pos) {
        return DEBT.getOrDefault(key(level, pos), 0.0F);
    }

    /** Gastar poder seca un poco el lugar (los nodos aguantan el triple). */
    static void deplete(ServerPlayer player, int amount) {
        if (!AtomicConfig.manaWorld() || amount <= 0 || player.isCreative()) return;
        ServerLevel level = (ServerLevel) player.level();
        BlockPos pos = player.blockPosition();
        float add = amount / 160.0F;
        if (place(level, pos) == Place.NODE) add /= 3.0F;
        DEBT.merge(key(level, pos), add, Float::sum);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (DEBT.isEmpty() || event.getServer().getTickCount() % 20 != 0) return;
        Iterator<Map.Entry<String, Float>> it = DEBT.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Float> e = it.next();
            float v = e.getValue() * 0.985F - 0.002F;
            if (v <= 0.01F) it.remove();
            else e.setValue(v);
        }
    }

    // ================================================================ efectos en la magia

    /** Recarga de poder según el lugar (al menos 1 si había recarga). */
    static int scaleRegen(ServerPlayer player, int regen) {
        if (regen <= 0) return regen;
        return Math.max(1, Math.round(regen * density(player)));
    }

    /** Intervalo de la compresión según el lugar (más rápido en los nodos). */
    static int scaleCompression(ServerPlayer player, int interval) {
        float d = Mth.clamp(density(player), 0.6F, 2.0F);
        return Math.max(4, Math.round(interval / d));
    }

    /** Fase de la luna: 0 llena, 4 nueva. */
    static int moonPhase(ServerLevel level) {
        // 26.x: la fase sale de los atributos de entorno (línea de tiempo de la luna).
        return level.environmentAttributes().getValue(net.minecraft.world.attribute.EnvironmentAttributes.MOON_PHASE, BlockPos.ZERO).ordinal();
    }

    /** Cuánto pesa el entorno sobre un elemento: clima, hora, luna, bioma, dimensión, agua. */
    public static float elementFactor(ServerPlayer player, Element e) {
        if (!AtomicConfig.manaWorld()) return 1.0F;
        ServerLevel level = (ServerLevel) player.level();
        BlockPos pos = player.blockPosition();
        boolean night = !level.isBrightOutside();
        boolean sky = level.canSeeSky(pos.above());
        boolean rain = level.isRainingAt(pos.above()) || level.isRaining() && sky;
        boolean thunder = level.isThundering() && sky;
        float temp = level.getBiome(pos).value().getBaseTemperature();
        boolean nether = level.dimension() == Level.NETHER;
        boolean end = level.dimension() == Level.END;
        boolean water = player.isInWater();
        int moon = moonPhase(level);
        float f = 1.0F;
        switch (e) {
            case FIRE -> {
                if (rain) f *= 0.8F;
                if (water) f *= 0.5F;
                if (nether) f *= 1.3F;
                else if (temp >= 1.5F) f *= 1.2F;
                else if (temp < 0.15F) f *= 0.85F;
            }
            case WATER -> {
                if (rain) f *= 1.25F;
                if (water) f *= 1.3F;
                if (nether) f *= 0.5F;
                else if (temp >= 1.5F) f *= 0.85F;
            }
            case ICE -> {
                if (temp < 0.15F) f *= 1.3F;
                if (nether) f *= 0.5F;
                else if (temp >= 1.5F) f *= 0.8F;
            }
            case LIGHTNING -> {
                if (thunder) f *= 1.5F;
                else if (rain) f *= 1.2F;
                if (water) f *= 1.2F;
            }
            case WIND -> {
                if (thunder) f *= 1.25F;
                if (player.getY() > 120) f *= 1.2F;
            }
            case EARTH, METAL -> {
                if (player.getY() < 40) f *= 1.15F;
            }
            case NATURE -> {
                if (!night && sky) f *= 1.15F;
                if (nether || end) f *= 0.7F;
            }
            case LIGHT -> {
                f *= night ? 0.85F : 1.2F;
                if (night && moon == 0) f *= 1.2F; // la luna llena también ilumina
            }
            case SHADOW -> {
                f *= night ? 1.2F : 0.9F;
                if (night && moon == 4) f *= 1.3F; // luna nueva
            }
            case VOID, GRAVITY, AETHER -> {
                if (end) f *= 1.25F;
                if (night) f *= 1.05F;
            }
            case WITHER, POISON -> {
                if (nether) f *= 1.15F;
                if (night) f *= 1.1F;
            }
            case TIME -> {
                if (night && moon == 0) f *= 1.2F;
            }
            default -> {}
        }
        if (night && moon == 0) f *= 1.15F; // luna llena: toda la magia más fuerte
        return f;
    }

    /** Factor medio de un tejido (los elementos se promedian). */
    static float weaveFactor(ServerPlayer player, java.util.Collection<Element> elements) {
        if (elements.isEmpty()) return 1.0F;
        float sum = 0;
        for (Element e : elements) sum += elementFactor(player, e);
        return sum / elements.size();
    }

    // ================================================================ lo que se ve y se siente

    private static final Map<UUID, Place> LAST_PLACE = new HashMap<>();

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 20 != 0 || !AtomicConfig.manaWorld()) return;
        ServerLevel level = (ServerLevel) player.level();
        BlockPos pos = player.blockPosition();
        Place now = place(level, pos);
        Place before = LAST_PLACE.put(player.getUUID(), now);
        if (before != null && before != now) {
            ChatFormatting color = switch (now) {
                case NODE -> ChatFormatting.AQUA;
                case LEY_LINE -> ChatFormatting.DARK_AQUA;
                case DEPLETED -> ChatFormatting.DARK_GRAY;
                default -> ChatFormatting.GRAY;
            };
            player.sendOverlayMessage(Component.translatable("mana_world.draxatomic.enter." + now.name().toLowerCase(java.util.Locale.ROOT))
                    .withStyle(color, ChatFormatting.ITALIC));
            if (now == Place.NODE) {
                level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.2F, 0.6F);
                Achievements.grant(player, "mana_node");
            }
        }
        // El nodo cercano se ve: una columna de luz que sube.
        if (hasLeyLines(level)) {
            Vec3 node = nearestNode(level, player.getX(), player.getZ());
            double dist = Math.hypot(node.x - player.getX(), node.z - player.getZ());
            BlockPos column = BlockPos.containing(node.x, 0, node.z);
            if (dist < 64 && level.isLoaded(column)) {
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
                level.sendParticles(ParticleTypes.END_ROD, node.x, y + 1, node.z, 6, 0.3, 2.5, 0.3, 0.02);
                level.sendParticles(ParticleTypes.ENCHANT, node.x, y + 1.5, node.z, 20, 1.5, 1.0, 1.5, 0.6);
            }
            if (now == Place.LEY_LINE && player.tickCount % 60 == 0) {
                level.sendParticles(ParticleTypes.ENCHANT, player.getX(), player.getY() + 0.2, player.getZ(), 8, 1.0, 0.1, 1.0, 0.3);
            }
        }
        if (now == Place.DEPLETED && player.getRandom().nextInt(3) == 0) {
            level.sendParticles(ParticleTypes.ASH, player.getX(), player.getY() + 1, player.getZ(), 12, 3.0, 1.0, 3.0, 0.0);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_PLACE.remove(event.getEntity().getUUID());
    }

    /** Lo que cuenta la Detección de maná sobre el lugar. */
    static Component report(ServerPlayer player) {
        ServerLevel level = (ServerLevel) player.level();
        float d = density(player);
        Component where = Component.translatable("mana_world.draxatomic.place." + place(level, player.blockPosition()).name().toLowerCase(java.util.Locale.ROOT));
        if (!hasLeyLines(level)) {
            return Component.translatable("mana_world.draxatomic.report.chaos", String.format(java.util.Locale.ROOT, "%.1f", d), where);
        }
        Vec3 node = nearestNode(level, player.getX(), player.getZ());
        double dx = node.x - player.getX();
        double dz = node.z - player.getZ();
        int dist = (int) Math.round(Math.hypot(dx, dz));
        // Rumbo cardinal: en Minecraft el norte es -Z.
        String[] dirs = {"south", "southwest", "west", "northwest", "north", "northeast", "east", "southeast"};
        double angle = Math.toDegrees(Math.atan2(-dx, dz));
        int idx = (int) Math.floorMod(Math.round(angle / 45.0), 8L);
        return Component.translatable("mana_world.draxatomic.report", String.format(java.util.Locale.ROOT, "%.1f", d), where,
                dist, Component.translatable("mana_world.draxatomic.dir." + dirs[idx]));
    }
}
