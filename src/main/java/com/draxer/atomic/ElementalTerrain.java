package com.draxer.atomic;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.AbstractCandleBlock;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.LightningRodBlock;
import net.minecraft.world.level.block.WeatheringCopper;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Los elementos cambian el terreno donde caen: el fuego enciende, el agua apaga y enfría la lava,
 * el hielo congela el agua, la tierra levanta púas y muros, el rayo carga los pararrayos, etc.
 *
 * <p>Todo lo que construye o borra (muros, puentes de hielo, grietas del vacío, cráteres...) es
 * <b>temporal</b>: vuelve solo a como estaba. Los cambios «naturales» (fuego, plantas cortadas o
 * marchitas, cultivos que crecen) son permanentes, salvo dentro de las ciudades. Nunca se tocan bloques
 * con contenido (cofres, hornos, carteles...) ni bloques irrompibles.
 */
@EventBusSubscriber(modid = DraxAtomic.MOD_ID)
public final class ElementalTerrain {
    private ElementalTerrain() {}

    /** Tope de bloques temporales vivos a la vez en todo el servidor. */
    private static final int MAX_TEMP = 6000;

    // ================================================================ entrada

    /** Un arte elemental cayó en {@code at}. */
    static void art(ServerLevel level, ServerPlayer player, Element e, Vec3 at) {
        if (!AtomicConfig.terrain()) return;
        Ctx c = new Ctx(level, player, at, e);
        switch (e) {
            case FIRE -> fire(c, 1.5 + c.bonus, 6);
            case WATER -> water(c, 3.0 + c.bonus);
            case ICE -> ice(c, 3.5 + c.bonus);
            case EARTH -> {
                if (player.getXRot() > 55.0F) earthWall(c);
                else spikes(c, 2.0 + c.bonus * 0.5);
            }
            case LIGHTNING -> lightning(c, 3.0);
            case WIND -> wind(c, 5.0 + c.bonus);
            case NATURE -> nature(c, 3.0 + c.bonus);
            case LIGHT -> light(c, 30 * 20);
            case WITHER -> wither(c, 2.5 + c.bonus * 0.5);
            case GRAVITY -> gravity(c, 3.0 + c.bonus);
            case VOID -> voidRift(c, 1.5 + c.bonus * 0.3, 4 * 20);
            case SOUND -> sound(c, 6.0 + c.bonus);
            case TIME -> time(c, 3.0 + c.bonus);
            case SLIME -> slimePad(c, 1);
            case METAL -> magnet(c, 10.0 + c.bonus * 2);
            default -> {}
        }
    }

    /** Un hechizo tejido con elementos estalló en {@code at}. */
    static void weave(ServerLevel level, ServerPlayer player, Vec3 at, Set<Element> elements) {
        if (!AtomicConfig.terrain()) return;
        for (Element e : elements) {
            if (e == Element.EARTH) {
                // En un tejido la tierra siempre sale en púas (el muro es del arte mirando al suelo).
                spikes(new Ctx(level, player, at, e), 2.0);
            } else if (e != Element.METAL && e != Element.CHAOS) {
                art(level, player, e, at);
            }
        }
    }

    /** Lo que una reacción le hace al terreno. */
    static void reaction(ServerLevel level, ServerPlayer player, Vec3 at, ElementalMagic.Reaction r) {
        if (!AtomicConfig.terrain()) return;
        Ctx c = new Ctx(level, player, at, r.a());
        switch (r) {
            case STEAM -> steam(c, 3.0);
            case MUD -> surfaceSwap(c, 3.0, s -> s.is(BlockTags.DIRT) || s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.FARMLAND),
                    Blocks.MUD.defaultBlockState(), 20 * 20);
            case MAGMA -> surfaceSwap(c, 2.5, s -> !s.is(Blocks.MAGMA_BLOCK), Blocks.MAGMA_BLOCK.defaultBlockState(), 12 * 20);
            case METEOR -> crater(c, 2.5, 30 * 20);
            case FIRESTORM -> fire(c, 4.0, 24);
            case THERMAL_SHOCK -> crack(c, 2.5);
            case BLACK_HOLE -> voidRift(c, 2.0, 5 * 20);
            case ANNIHILATION -> voidRift(c, 3.0, 6 * 20);
            case ELECTROCUTION, TEMPEST, PLASMA -> lightning(c, 4.0);
            default -> {}
        }
    }

    // ================================================================ contexto y permisos

    private static final class Ctx {
        final ServerLevel level;
        final ServerPlayer player;
        final Vec3 at;
        final BlockPos center;
        /** Radio extra por maestría (0 a 1,5). */
        final double bonus;
        /** ¿Se permiten cambios permanentes aquí? */
        final boolean permanent;

        Ctx(ServerLevel level, ServerPlayer player, Vec3 at, Element e) {
            this.level = level;
            this.player = player;
            this.at = at;
            this.center = BlockPos.containing(at);
            this.bonus = Math.min(1.5, Mastery.level(player, e) * 0.15);
            this.permanent = AtomicConfig.terrainPermanent() && (AtomicConfig.terrainInCities() || !inCity(level, at));
        }

        boolean canEdit(BlockPos pos) {
            return level.isLoaded(pos) && level.getWorldBorder().isWithinBounds(pos) && level.mayInteract(player, pos);
        }

        /** Bloque que se puede cambiar: sin contenido y rompible. */
        boolean plain(BlockPos pos, BlockState state) {
            if (!canEdit(pos) || state.hasBlockEntity()) return false;
            float hardness = state.getDestroySpeed(level, pos);
            return hardness >= 0 && hardness < 50;
        }
    }

    private static boolean inCity(ServerLevel level, Vec3 at) {
        for (CityLayout.Kind kind : CityLayout.Kind.values()) {
            if (Cities.siteAt(level, kind, at.x, at.z).isPresent()) return true;
        }
        return false;
    }

    /** Posiciones dentro de una esfera (achatada en Y). */
    private static List<BlockPos> sphere(BlockPos center, double radius, int down, int up) {
        List<BlockPos> out = new ArrayList<>();
        int r = Mth.ceil(radius);
        double r2 = radius * radius;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r2) continue;
                for (int dy = -down; dy <= up; dy++) out.add(center.offset(dx, dy, dz));
            }
        }
        return out;
    }

    /** El bloque de suelo (con aire o planta encima) de cada columna dentro del radio. */
    private static List<BlockPos> surface(Ctx c, double radius) {
        List<BlockPos> out = new ArrayList<>();
        int r = Mth.ceil(radius);
        double r2 = radius * radius;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r2) continue;
                for (int dy = 2; dy >= -3; dy--) {
                    BlockPos p = c.center.offset(dx, dy, dz);
                    BlockState s = c.level.getBlockState(p);
                    BlockState above = c.level.getBlockState(p.above());
                    if (!s.isAir() && s.getFluidState().isEmpty() && !s.canBeReplaced()
                            && (above.isAir() || above.canBeReplaced() && above.getFluidState().isEmpty())) {
                        out.add(p);
                        break;
                    }
                }
            }
        }
        return out;
    }

    // ================================================================ elementos

    /** Fuego: enciende el suelo, prende fogatas y velas, derrite nieve y hielo. */
    private static void fire(Ctx c, double radius, int maxFires) {
        int fires = 0;
        for (BlockPos p : sphere(c.center, radius, 2, 2)) {
            if (!c.canEdit(p)) continue;
            BlockState s = c.level.getBlockState(p);
            if ((s.getBlock() instanceof CampfireBlock || s.getBlock() instanceof AbstractCandleBlock)
                    && s.hasProperty(BlockStateProperties.LIT) && !s.getValue(BlockStateProperties.LIT)
                    && !(s.hasProperty(BlockStateProperties.WATERLOGGED) && s.getValue(BlockStateProperties.WATERLOGGED))) {
                c.level.setBlock(p, s.setValue(BlockStateProperties.LIT, true), Block.UPDATE_ALL);
            } else if (s.is(Blocks.SNOW) || s.is(Blocks.POWDER_SNOW)) {
                c.level.removeBlock(p, false);
            } else if (s.is(Blocks.ICE) || s.is(Blocks.FROSTED_ICE)) {
                c.level.setBlock(p, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
            } else if (c.permanent && fires < maxFires && s.isAir() && c.level.getRandom().nextFloat() < 0.6F) {
                BlockState flame = BaseFireBlock.getState(c.level, p);
                if (flame.canSurvive(c.level, p)) {
                    c.level.setBlock(p, flame, Block.UPDATE_ALL);
                    fires++;
                }
            }
        }
    }

    /** Agua: apaga el fuego, enfría la lava (obsidiana o piedra) y riega la tierra de cultivo. */
    private static void water(Ctx c, double radius) {
        boolean hiss = false;
        for (BlockPos p : sphere(c.center, radius, 2, 2)) {
            if (!c.canEdit(p)) continue;
            BlockState s = c.level.getBlockState(p);
            if (s.is(BlockTags.FIRE)) {
                c.level.removeBlock(p, false);
                hiss = true;
            } else if (s.getBlock() instanceof CampfireBlock && s.getValue(BlockStateProperties.LIT)) {
                c.level.setBlock(p, s.setValue(BlockStateProperties.LIT, false), Block.UPDATE_ALL);
                hiss = true;
            } else if (s.is(Blocks.LAVA)) {
                c.level.setBlock(p, s.getFluidState().isSource() ? Blocks.OBSIDIAN.defaultBlockState()
                        : Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_ALL);
                c.level.levelEvent(1501, p, 0); // humo y siseo de la lava al enfriarse
            } else if (s.is(Blocks.FARMLAND) && s.getValue(FarmBlock.MOISTURE) < FarmBlock.MAX_MOISTURE) {
                c.level.setBlock(p, s.setValue(FarmBlock.MOISTURE, FarmBlock.MAX_MOISTURE), Block.UPDATE_CLIENTS);
            }
        }
        if (hiss) c.level.playSound(null, c.center, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.8F, 1.2F);
    }

    /** Hielo: congela el agua (hielo que se derrite solo), enfría la lava y cubre el suelo de nieve. */
    private static void ice(Ctx c, double radius) {
        water(c, radius * 0.6);
        for (BlockPos p : sphere(c.center, radius, 3, 1)) {
            if (!c.canEdit(p)) continue;
            BlockState s = c.level.getBlockState(p);
            if (s.is(Blocks.WATER) && s.getFluidState().isSource() && c.level.getBlockState(p.above()).isAir()) {
                c.level.setBlock(p, Blocks.FROSTED_ICE.defaultBlockState(), Block.UPDATE_ALL);
                c.level.scheduleTick(p, Blocks.FROSTED_ICE, Mth.nextInt(c.level.getRandom(), 160, 260));
            }
        }
        BlockState snow = Blocks.SNOW.defaultBlockState();
        for (BlockPos ground : surface(c, radius * 0.8)) {
            BlockPos p = ground.above();
            if (c.canEdit(p) && c.level.getBlockState(p).isAir() && snow.canSurvive(c.level, p)) place(c, p, snow, 20 * 20);
        }
        c.level.sendParticles(ParticleTypes.SNOWFLAKE, c.at.x, c.at.y + 0.5, c.at.z, 40, radius * 0.5, 0.3, radius * 0.5, 0.02);
    }

    /** Tierra: púas de tierra que salen del suelo y vuelven a hundirse. */
    private static void spikes(Ctx c, double radius) {
        var random = c.level.getRandom();
        for (BlockPos ground : surface(c, radius)) {
            if (random.nextFloat() > 0.55F) continue;
            int h = 1 + random.nextInt(2);
            for (int i = 1; i <= h; i++) {
                BlockPos p = ground.above(i);
                BlockState s = c.level.getBlockState(p);
                if (!(s.isAir() || s.canBeReplaced()) || hasEntityInside(c.level, p)) break;
                place(c, p, (i == h ? Blocks.POINTED_DRIPSTONE : Blocks.DRIPSTONE_BLOCK).defaultBlockState(), 8 * 20);
            }
        }
    }

    /** Tierra mirando al suelo: un muro de 5×3 delante tuyo que dura 15 segundos. */
    private static void earthWall(Ctx c) {
        Direction facing = c.player.getDirection();
        Direction side = facing.getClockWise();
        BlockPos base = c.player.blockPosition().relative(facing, 3);
        // Busca el suelo bajo la base del muro.
        for (int i = 0; i < 4 && c.level.getBlockState(base.below()).isAir(); i++) base = base.below();
        BlockState wall = Blocks.PACKED_MUD.defaultBlockState();
        for (int w = -2; w <= 2; w++) {
            for (int h = 0; h < 3; h++) {
                BlockPos p = base.relative(side, w).above(h);
                BlockState s = c.level.getBlockState(p);
                if ((s.isAir() || s.canBeReplaced()) && !hasEntityInside(c.level, p)) place(c, p, wall, 15 * 20);
            }
        }
        c.level.playSound(null, base, SoundEvents.ROOTED_DIRT_PLACE, SoundSource.PLAYERS, 1.4F, 0.6F);
        c.level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, base.getX() + 0.5, base.getY() + 0.2, base.getZ() + 0.5, 6, 1.5, 0.1, 1.5, 0.01);
    }

    /** Rayo: activa los pararrayos (señal de redstone), limpia el cobre oxidado y vitrifica la arena. */
    private static void lightning(Ctx c, double radius) {
        int glass = 0;
        for (BlockPos p : sphere(c.center, radius, 3, 3)) {
            if (!c.canEdit(p)) continue;
            BlockState s = c.level.getBlockState(p);
            if (s.getBlock() instanceof LightningRodBlock rod) {
                rod.onLightningStrike(s, c.level, p);
                c.level.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX() + 0.5, p.getY() + 1, p.getZ() + 0.5, 12, 0.2, 0.4, 0.2, 0.2);
            } else if (s.getBlock() instanceof WeatheringCopper && !s.hasBlockEntity()) {
                BlockState clean = WeatheringCopper.getFirst(s);
                if (clean != s) c.level.setBlock(p, clean, Block.UPDATE_ALL);
            } else if (c.permanent && glass < 3 && s.is(BlockTags.SAND) && !s.hasBlockEntity()
                    && p.distSqr(c.center) <= 3 && c.level.getRandom().nextFloat() < 0.4F) {
                c.level.setBlock(p, Blocks.GLASS.defaultBlockState(), Block.UPDATE_ALL);
                glass++;
            }
        }
    }

    /** Viento: corta el pasto y la nieve, y apaga el fuego. */
    private static void wind(Ctx c, double radius) {
        int cut = 0;
        for (BlockPos p : sphere(c.center, radius, 2, 2)) {
            if (!c.canEdit(p) || cut >= 40) continue;
            BlockState s = c.level.getBlockState(p);
            if (s.is(BlockTags.FIRE)) {
                c.level.removeBlock(p, false);
            } else if (c.permanent && !s.isAir() && s.canBeReplaced() && s.getFluidState().isEmpty() && !s.hasBlockEntity()) {
                c.level.destroyBlock(p, true, c.player);
                cut++;
            }
        }
    }

    /** Naturaleza: los cultivos y brotes crecen como con polvo de hueso y la tierra se cubre de pasto. */
    private static void nature(Ctx c, double radius) {
        var random = c.level.getRandom();
        int grown = 0;
        for (BlockPos p : sphere(c.center, radius, 2, 2)) {
            if (!c.canEdit(p) || grown >= 24) continue;
            BlockState s = c.level.getBlockState(p);
            if (s.getBlock() instanceof BonemealableBlock crop && !s.is(Blocks.GRASS_BLOCK) && !s.is(Blocks.MOSS_BLOCK)
                    && !s.is(BlockTags.NYLIUM) && crop.isValidBonemealTarget(c.level, p, s)) {
                if (crop.isBonemealSuccess(c.level, random, p, s)) crop.performBonemeal(c.level, random, p, s);
                c.level.levelEvent(1505, p, 15); // partículas del polvo de hueso
                grown++;
            } else if (c.permanent && s.is(Blocks.DIRT) && c.level.getBlockState(p.above()).isAir()) {
                c.level.setBlock(p, Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
                grown++;
            }
        }
    }

    /** Luz: deja una luz invisible donde cae que se apaga sola. */
    private static void light(Ctx c, int ticks) {
        BlockPos p = c.center;
        for (int i = 0; i < 3 && !c.level.getBlockState(p).isAir(); i++) p = p.above();
        if (c.canEdit(p) && c.level.getBlockState(p).isAir()) place(c, p, Blocks.LIGHT.defaultBlockState(), ticks);
    }

    /** Wither: el pasto se seca, las flores y las hojas mueren. */
    private static void wither(Ctx c, double radius) {
        if (!c.permanent) return;
        for (BlockPos p : sphere(c.center, radius, 2, 3)) {
            if (!c.canEdit(p)) continue;
            BlockState s = c.level.getBlockState(p);
            if (s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.MYCELIUM) || s.is(Blocks.PODZOL)) {
                c.level.setBlock(p, Blocks.COARSE_DIRT.defaultBlockState(), Block.UPDATE_ALL);
            } else if (s.getBlock() instanceof FlowerBlock || s.is(BlockTags.LEAVES)
                    || s.is(Blocks.SHORT_GRASS) || s.is(Blocks.TALL_GRASS) || s.is(Blocks.FERN)) {
                c.level.destroyBlock(p, false, c.player);
            }
        }
        c.level.sendParticles(ParticleTypes.SMOKE, c.at.x, c.at.y + 0.3, c.at.z, 30, radius * 0.5, 0.3, radius * 0.5, 0.01);
    }

    /** Gravedad: la arena, la grava y lo suelto que esté en el aire se viene abajo. */
    private static void gravity(Ctx c, double radius) {
        int fell = 0;
        for (BlockPos p : sphere(c.center, radius, 3, 4)) {
            if (fell >= 32 || !c.canEdit(p)) continue;
            BlockState s = c.level.getBlockState(p);
            if (s.getBlock() instanceof FallingBlock && FallingBlock.isFree(c.level.getBlockState(p.below())) && p.getY() > c.level.getMinY()) {
                FallingBlockEntity.fall(c.level, p, s);
                fell++;
            }
        }
    }

    /** Vacío: los bloques se desvanecen unos segundos y vuelven. */
    private static void voidRift(Ctx c, double radius, int ticks) {
        int gone = 0;
        for (BlockPos p : sphere(c.center, radius, Mth.ceil(radius), Mth.ceil(radius))) {
            if (p.distToCenterSqr(c.at) > radius * radius) continue;
            BlockState s = c.level.getBlockState(p);
            if (s.isAir() || !s.getFluidState().isEmpty() || !c.plain(p, s)) continue;
            if (place(c, p, Blocks.AIR.defaultBlockState(), ticks)) gone++;
        }
        if (gone > 0) {
            c.level.sendParticles(ParticleTypes.REVERSE_PORTAL, c.at.x, c.at.y, c.at.z, 40, radius * 0.5, radius * 0.5, radius * 0.5, 0.05);
            c.level.playSound(null, c.center, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8F, 0.5F);
        }
    }

    /** Sonido: el vidrio cercano estalla y se rearma al rato. */
    private static void sound(Ctx c, double radius) {
        int broke = 0;
        for (BlockPos p : sphere(c.center, radius, 3, 3)) {
            if (broke >= 48) break;
            BlockState s = c.level.getBlockState(p);
            if (!(s.is(Tags.Blocks.GLASS_BLOCKS) || s.is(Tags.Blocks.GLASS_PANES)) || !c.plain(p, s)) continue;
            c.level.levelEvent(2001, p, Block.getId(s)); // partículas y sonido de rotura
            if (place(c, p, Blocks.AIR.defaultBlockState(), 10 * 20)) broke++;
        }
    }

    /** Tiempo: todo lo que crece o cambia solo avanza de golpe (cultivos, brotes, cobre...). */
    private static void time(Ctx c, double radius) {
        var random = c.level.getRandom();
        List<BlockPos> ticking = new ArrayList<>();
        for (BlockPos p : sphere(c.center, radius, 2, 2)) {
            if (c.canEdit(p) && c.level.getBlockState(p).isRandomlyTicking()) ticking.add(p);
        }
        if (ticking.isEmpty()) return;
        for (int i = 0; i < 40; i++) {
            BlockPos p = ticking.get(random.nextInt(ticking.size()));
            BlockState s = c.level.getBlockState(p);
            if (s.isRandomlyTicking() && !(s.is(BlockTags.LEAVES))) s.randomTick(c.level, p, random);
        }
        c.level.sendParticles(ParticleTypes.ENCHANT, c.at.x, c.at.y + 0.5, c.at.z, 40, radius * 0.5, 0.5, radius * 0.5, 0.5);
    }

    /** Slime: el suelo se vuelve bloques de slime para rebotar durante 10 segundos. */
    private static void slimePad(Ctx c, int radius) {
        for (BlockPos ground : surface(c, radius + 0.5)) {
            BlockState s = c.level.getBlockState(ground);
            if (c.plain(ground, s)) place(c, ground, Blocks.SLIME_BLOCK.defaultBlockState(), 10 * 20);
        }
    }

    /** Metal: magnetismo, los objetos y la experiencia del suelo vuelan hacia ti. */
    private static void magnet(Ctx c, double radius) {
        Vec3 to = c.player.position().add(0, 1, 0);
        AABB box = new AABB(c.at, c.at).inflate(radius);
        for (ItemEntity item : c.level.getEntitiesOfClass(ItemEntity.class, box, i -> i.isAlive())) pull(item, to);
        for (ExperienceOrb orb : c.level.getEntitiesOfClass(ExperienceOrb.class, box, o -> o.isAlive())) pull(orb, to);
    }

    private static void pull(net.minecraft.world.entity.Entity e, Vec3 to) {
        Vec3 d = to.subtract(e.position());
        double len = Math.max(1, d.length());
        e.setDeltaMovement(d.scale(Math.min(1.2, 0.25 + len * 0.06) / len).add(0, 0.2, 0));
        e.hurtMarked = true;
    }

    // ================================================================ reacciones

    /** Vapor: el agua de la zona se evapora unos segundos. */
    private static void steam(Ctx c, double radius) {
        for (BlockPos p : sphere(c.center, radius, 2, 1)) {
            BlockState s = c.level.getBlockState(p);
            if (s.is(Blocks.WATER) && c.canEdit(p)) place(c, p, Blocks.AIR.defaultBlockState(), 15 * 20);
        }
    }

    /** Cambia el bloque de suelo por otro un rato (lodo, magma...). */
    private static void surfaceSwap(Ctx c, double radius, java.util.function.Predicate<BlockState> which, BlockState to, int ticks) {
        for (BlockPos ground : surface(c, radius)) {
            BlockState s = c.level.getBlockState(ground);
            if (which.test(s) && s.isFaceSturdy(c.level, ground, Direction.UP) && c.plain(ground, s)) place(c, ground, to, ticks);
        }
    }

    /** Meteoro: un cráter en la tierra y la piedra que se rellena solo. */
    private static void crater(Ctx c, double radius, int ticks) {
        for (BlockPos p : sphere(c.center, radius, Mth.ceil(radius), 0)) {
            if (p.distToCenterSqr(c.at) > radius * radius) continue;
            BlockState s = c.level.getBlockState(p);
            if ((s.is(BlockTags.MINEABLE_WITH_SHOVEL) || s.is(BlockTags.BASE_STONE_OVERWORLD)) && c.plain(p, s)) {
                place(c, p, Blocks.AIR.defaultBlockState(), ticks);
            }
        }
    }

    /** Choque térmico: la piedra se resquebraja (piedra → adoquín, ladrillos → agrietados). */
    private static void crack(Ctx c, double radius) {
        if (!c.permanent) return;
        for (BlockPos p : sphere(c.center, radius, 2, 2)) {
            if (!c.canEdit(p)) continue;
            BlockState s = c.level.getBlockState(p);
            BlockState to = s.is(Blocks.STONE) ? Blocks.COBBLESTONE.defaultBlockState()
                    : s.is(Blocks.STONE_BRICKS) ? Blocks.CRACKED_STONE_BRICKS.defaultBlockState()
                    : s.is(Blocks.DEEPSLATE_BRICKS) ? Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState()
                    : s.is(Blocks.ICE) || s.is(Blocks.PACKED_ICE) ? Blocks.WATER.defaultBlockState() : null;
            if (to != null) c.level.setBlock(p, to, Block.UPDATE_ALL);
        }
    }

    // ================================================================ bloques temporales

    private record Temp(ServerLevel level, BlockPos pos, BlockState original, BlockState placed, long until) {}

    private static final Map<String, Temp> TEMP = new LinkedHashMap<>();

    private static String key(ServerLevel level, BlockPos pos) {
        return level.dimension() + "|" + pos.asLong();
    }

    /**
     * Pone un bloque temporal (también aire, para «borrar» un rato). Guarda el original y lo devuelve al
     * terminar, sin avisar a los vecinos para no romper antorchas ni hacer correr el agua.
     */
    private static boolean place(Ctx c, BlockPos pos, BlockState state, int ticks) {
        if (!c.canEdit(pos)) return false;
        long until = c.level.getGameTime() + ticks;
        String k = key(c.level, pos);
        Temp old = TEMP.get(k);
        if (old != null) {
            if (c.level.getBlockState(pos) == old.placed()) TEMP.put(k, new Temp(old.level(), pos, old.original(), old.placed(), Math.max(until, old.until())));
            return false;
        }
        if (TEMP.size() >= MAX_TEMP) return false;
        BlockState original = c.level.getBlockState(pos);
        if (original == state || original.hasBlockEntity() || original.getDestroySpeed(c.level, pos) < 0) return false;
        if (!c.level.setBlock(pos, state, Block.UPDATE_CLIENTS)) return false;
        TEMP.put(k, new Temp(c.level, pos.immutable(), original, state, until));
        return true;
    }

    private static boolean hasEntityInside(ServerLevel level, BlockPos pos) {
        return !level.getEntitiesOfClass(LivingEntity.class, new AABB(pos), LivingEntity::isAlive).isEmpty();
    }

    private static void restore(Temp t) {
        if (t.level().getBlockState(t.pos()) == t.placed()) t.level().setBlock(t.pos(), t.original(), Block.UPDATE_CLIENTS);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (TEMP.isEmpty() || event.getServer().getTickCount() % 5 != 0) return;
        Iterator<Temp> it = TEMP.values().iterator();
        while (it.hasNext()) {
            Temp t = it.next();
            if (t.level().getGameTime() < t.until() || !t.level().isLoaded(t.pos())) continue;
            // No rellenar un bloque con alguien adentro (lo asfixiaría): espera a que salga.
            if (!t.original().getCollisionShape(t.level(), t.pos()).isEmpty() && hasEntityInside(t.level(), t.pos())) continue;
            restore(t);
            it.remove();
        }
    }

    /** Al cerrar el servidor todo vuelve a su lugar (si no, quedaría para siempre). */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (Temp t : TEMP.values()) restore(t);
        TEMP.clear();
    }

    /** Para las pruebas: cuántos bloques temporales hay vivos. */
    static int tempCount() {
        return TEMP.size();
    }
}
