package com.draxer.atomic;

import java.util.List;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

/**
 * Solo CI (-Ddraxatomic.selfTest=true): al arrancar el servidor revisa que existan las
 * plantillas de estructura y los intercambios, crea cada entidad, coloca las estructuras y lanza
 * cada Atomic con un jugador falso. Todo queda en el log con el prefijo DRAXTEST.
 */
@EventBusSubscriber(modid = DraxAtomic.MOD_ID)
public final class SelfTest {
    private SelfTest() {}

    private static final Logger LOG = LogUtils.getLogger();

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        if (!Boolean.getBoolean("draxatomic.selfTest")) return;
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        step("templates", () -> {
            java.util.Set<String> names = new java.util.TreeSet<>();
            names.add("mitsugoshi_store");
            for (CityLayout.Kind kind : CityLayout.Kind.values()) {
                CityLayout layout = new CityLayout(kind, 1L);
                for (int i = 0; i < kind.cells; i++) for (int j = 0; j < kind.cells; j++) {
                    String t = layout.template(i, j);
                    if (t != null) names.add(t);
                }
            }
            int missing = 0;
            for (String name : names) {
                boolean found = level.getStructureManager().get(Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, name)).isPresent();
                if (!found) missing++;
                LOG.info("DRAXTEST template {} {}", name, found ? "OK" : "MISSING");
            }
            LOG.info("DRAXTEST templates total={} missing={}", names.size(), missing);
        });
        step("block_ids", () -> {
            // Cada bloque usado en las plantillas debe existir en esta versión (si no, se coloca aire).
            try (var in = SelfTest.class.getResourceAsStream("/assets/draxatomic/selftest/blocks.txt")) {
                if (in == null) return;
                int bad = 0;
                for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
                    String id = line.trim();
                    if (id.isEmpty()) continue;
                    if (!net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(Identifier.parse(id))) {
                        LOG.info("DRAXTEST unknown_block {}", id);
                        bad++;
                    }
                }
                LOG.info("DRAXTEST block_ids unknown={}", bad);
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
        step("trades", () -> {
            var sets = server.registryAccess().lookupOrThrow(Registries.TRADE_SET);
            for (int i = 1; i <= 5; i++) {
                var key = ResourceKey.create(Registries.TRADE_SET,
                        Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "mitsugoshi_clerk/level_" + i));
                LOG.info("DRAXTEST trade_set level_{} {}", i, sets.get(key).isPresent() ? "OK" : "MISSING");
            }
        });
        BlockPos base = new BlockPos(2000, 120, 2000);
        step("entities", () -> {
            for (var type : new net.minecraft.world.entity.EntityType<?>[] {
                    ShadowGarden.ALLY.value(), Cult.CULTIST.value(), Cult.KNIGHT.value(),
                    Vampires.SERVANT.value(), Vampires.CRIMSON.value(), Vampires.ELIZABETH.value(), Vampires.AURORA.value(), Tournament.DUELIST.value(),
                    Monsters.CHILD_3.value(), Monsters.CHILD_2.value(), Monsters.CHILD_1.value(), Monsters.POSSESSED.value(), Monsters.BANDIT.value(),
                    Monsters.FIGHTER.value(), Monsters.BLOOD_HOUND.value(), Monsters.CHIMERA.value(), Monsters.CHIMERA_ALPHA.value(),
                    Monsters.BLOOD_BAT.value(), Monsters.SLIME_GOLEM.value(), Monsters.SHADOW_BEAST.value(), Monsters.MANA_WRAITH.value()}) {
                var entity = type.create(level, EntitySpawnReason.COMMAND);
                if (entity == null) {
                    LOG.info("DRAXTEST entity {} NULL", type);
                    continue;
                }
                entity.snapTo(base.getX() + 0.5, base.getY(), base.getZ() + 0.5, 0, 0);
                if (entity instanceof Mob mob) mob.setNoAi(true);
                LOG.info("DRAXTEST entity {} {}", type, level.addFreshEntity(entity) ? "OK" : "REJECTED");
            }
        });
        var commands = server.getCommands();
        var source = server.createCommandSourceStack();
        step("place", () -> {
            commands.performPrefixedCommand(source, "forceload add 3000 3000 3060 3060");
            commands.performPrefixedCommand(source, "place structure draxatomic:mitsugoshi_store 3000 100 3000");
            commands.performPrefixedCommand(source, "locate structure draxatomic:mitsugoshi_store");
        });
        step("cities", () -> {
            for (CityLayout.Kind kind : CityLayout.Kind.values()) {
                var site = Cities.nearest(level, kind, BlockPos.ZERO, 4);
                LOG.info("DRAXTEST city {} {}", kind, site.map(s -> s.centerX() + "," + s.centerZ() + " cells=" + Cities.total(s)).orElse("NONE"));
            }
            // Coloca algunas cuadras grandes en una zona cargada a la fuerza.
            commands.performPrefixedCommand(source, "forceload add 5000 5000 5490 5070");
            int k = 0;
            for (String t : new String[] {"city/midgar/castle", "city/oriana/palace", "city/midgar/houses_a", "city/oriana/houses_a", "city/sanctuary/temple", "city/lawless/crimson_tower", "city/cult_base/laboratory"}) {
                Cities.placeCell(level, t, 5000 + k * 70, 90, 5000, 64, 1L);
                LOG.info("DRAXTEST placed {}", t);
                k++;
            }
            LOG.info("DRAXTEST cult_base beasts={} foes={}",
                    level.getEntitiesOfClass(BeastEntity.class, new net.minecraft.world.phys.AABB(5410, 60, 4990, 5490, 160, 5080)).size(),
                    level.getEntitiesOfClass(FoeEntity.class, new net.minecraft.world.phys.AABB(5410, 60, 4990, 5490, 160, 5080)).size());
            LOG.info("DRAXTEST npcs={} guards={}",
                    level.getEntitiesOfClass(StoryNpcEntity.class, new net.minecraft.world.phys.AABB(4990, 60, 4990, 5300, 160, 5080)).size(),
                    level.getEntitiesOfClass(KingdomGuardEntity.class, new net.minecraft.world.phys.AABB(4990, 60, 4990, 5300, 160, 5080)).size());
        });
        step("atomics", () -> {
            var fake = FakePlayerFactory.getMinecraft(level);
            fake.snapTo(base.getX() + 0.5, base.getY(), base.getZ() + 0.5, 0, 0);
            AtomicBlast.detonate(level, fake);
            LOG.info("DRAXTEST allRange targets={} radius={}", AtomicVariants.allRange(level, fake), AtomicVariants.allRangeRadius(fake, 1));
            AtomicVariants.recovery(level, fake);
            SlimeSkills.whip(level, fake);
            SlimeSkills.dash(level, fake);
        });
        step("fx3d", () -> {
            net.minecraft.world.phys.Vec3 at = new net.minecraft.world.phys.Vec3(5010, 120, 5010);
            java.util.UUID id = Fx3D.piece(level, at, "minecraft:amethyst_block",
                    Fx3D.pose(net.minecraft.world.phys.Vec3.ZERO, new net.minecraft.world.phys.Vec3(0, 1, 0), 0, 1, 1, 1), 1,
                    Fx3D.pose(new net.minecraft.world.phys.Vec3(0, 2, 0), new net.minecraft.world.phys.Vec3(0, 1, 0), 1.5F, 0.2, 0.2, 0.2), 10);
            LOG.info("DRAXTEST fx3d spawned={}", id != null && level.getEntity(id) != null);
            // Muestra en el registro el error del comando si lo hubiera.
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withLevel(level),
                    "summon minecraft:item_display 5012 120 5012 {Tags:[\"drax_fx_test\"],CustomName:\"drax_fx\",item:{id:\"minecraft:amethyst_block\",count:1},item_display:\"fixed\",transformation:{translation:[0f,0f,0f],left_rotation:{angle:0.5f,axis:[0f,1f,0f]},right_rotation:[0f,0f,0f,1f],scale:[1f,1f,1f]}}");
        });
        step("magic", () -> {
            List<String> problems = new java.util.ArrayList<>();
            // Cada hechizo que no es de sangre lo enseña algún grimorio de escuela.
            for (MagicState.Spell spell : MagicState.Spell.values()) {
                if (spell.blood()) continue;
                boolean taught = false;
                for (net.minecraft.world.item.Item item : Grimoires.all()) {
                    if (item instanceof GrimoireItem g && g.teaches().contains(spell)) taught = true;
                }
                if (!taught) problems.add("sin grimorio: " + spell.id());
            }
            // Motor de tejido: formas, nombres, probabilidades y costos con muchas piezas.
            List<MagicState.Spell> big = List.of(MagicState.Spell.PROJECTION, MagicState.Spell.OVERLOAD, MagicState.Spell.SHADOW_MODE,
                    MagicState.Spell.BLOOD_DRAIN, MagicState.Spell.MANA_SENSE, MagicState.Spell.FLIGHT);
            if (SpellWeaver.form(big) != SpellWeaver.Form.BEAM || SpellWeaver.runes(big).size() != 5) problems.add("forma/runas");
            if (SpellWeaver.form(List.of(MagicState.Spell.OVERLOAD, MagicState.Spell.AWAKENING)) != SpellWeaver.Form.NOVA) problems.add("estallido");
            if (!(SpellWeaver.chance(2, 3, 0) > 0.9F) || !(SpellWeaver.chance(6, 3, 0) < 0.2F) || !(SpellWeaver.chance(2, 0, 0) < 0.3F)) problems.add("probabilidad");
            if (SpellWeaver.capacity(10) != SpellWeaver.MAX_PARTS || SpellWeaver.capacity(2) != 1) problems.add("capacidad");
            // Elementos: reacciones, debilidades y guardado de tejidos con elementos.
            if (ElementalMagic.reactions(List.of(Element.VOID, Element.GRAVITY)).size() != 1) problems.add("agujero negro");
            if (ElementalMagic.reactions(List.of(Element.FIRE, Element.WATER, Element.WIND)).size() != 2) problems.add("reacciones");
            for (Element e : Element.values()) {
                if (Element.byId(e.id()) != e) problems.add("elemento " + e.id());
                if (e.fused() && (e.fusionA().fused() || e.fusionB().fused() || e.fusionA() == e.fusionB())) problems.add("fusión " + e.id());
            }
            java.util.Set<String> pairs = new java.util.HashSet<>();
            for (Element e : Element.values()) {
                if (e.fused() && !pairs.add(e.fusionA().id() + "+" + e.fusionB().id())) problems.add("fusión repetida " + e.id());
            }
            for (ElementalMagic.Reaction r : ElementalMagic.Reaction.values()) {
                for (Element e : Element.values()) {
                    if (e.fused() && java.util.Set.of(e.fusionA(), e.fusionB()).equals(java.util.Set.of(r.a(), r.b()))) problems.add("reacción y fusión iguales " + r.id());
                }
            }
            MagicState elementState = MagicState.EMPTY.withAffinity(Element.FIRE).withElement(Element.WATER)
                    .withWoven(1, List.of(MagicState.Spell.PROJECTION), List.of(Element.FIRE, Element.WATER));
            if (!elementState.knows(Element.FIRE) || !elementState.knows(Element.WATER) || elementState.knows(Element.VOID)
                    || elementState.wovenElements(1).size() != 2 || elementState.woven(1).size() != 1) problems.add("estado elemental");
            LOG.info("DRAXTEST element name={}", SpellWeaver.name(List.of(MagicState.Spell.PROJECTION), List.of(Element.FIRE, Element.WATER)).getString());
            String name = SpellWeaver.name(big).getString();
            if (name.isEmpty()) problems.add("nombre");
            LOG.info("DRAXTEST weave name={}", name);
            for (int n = 0; n <= Mastery.MAX_LEVEL; n++) {
                if (Mastery.level(Mastery.xpFor(n)) != n) problems.add("curva de maestría: " + n);
            }
            // Guardado: la maestría y las combinaciones sobreviven al guardar y cargar.
            MagicState st = MagicState.EMPTY.learn(MagicState.Spell.PROJECTION).withMastery(MagicState.Spell.PROJECTION, 777)
                    .withStability(2).withWoven(3, big).withWeave(3);
            var tag = MagicState.CODEC.codec().encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, st).getOrThrow();
            MagicState back = MagicState.CODEC.codec().parse(net.minecraft.nbt.NbtOps.INSTANCE, tag).getOrThrow();
            if (back.masteryXp(MagicState.Spell.PROJECTION) != 777 || back.stability() != 2 || !back.woven(3).equals(big) || back.weave() != 3
                    || !back.knows(MagicState.Spell.PROJECTION) || back.knows(MagicState.Spell.FLIGHT)) problems.add("guardado");
            LOG.info("DRAXTEST magic ok={} spells={} grimoires={} problems={}", problems.isEmpty(),
                    MagicState.Spell.values().length, Grimoires.all().size(), problems);
        });
        LOG.info("DRAXTEST done");
    }

    private static void step(String name, Runnable body) {
        try {
            body.run();
            LOG.info("DRAXTEST step {} OK", name);
        } catch (Throwable t) {
            LOG.error("DRAXTEST step {} FAILED", name, t);
        }
    }
}
