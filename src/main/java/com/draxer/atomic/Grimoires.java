package com.draxer.atomic;

import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredHolder;

/**
 * Registro de grimorios por escuela y rareza, y de dónde salen:
 * <ul>
 *   <li>Al entrar por primera vez: un grimorio común de una escuela al azar (se empieza sin hechizos).</li>
 *   <li>Enemigos: los Niños del Culto sueltan de sombra; Poseídos, cultistas y espectros, de maná;
 *   los gólems de limo, de slime. Los jefes sueltan raros y la Quimera Alfa y el Caballero del Vacío,
 *   el Grimorio prohibido.</li>
 *   <li>La tienda Mitsugoshi (nivel 4) y misiones de los personajes.</li>
 *   <li>El "Grimorio por descifrar" original sigue saliendo de bibliotecas, mazmorras y encantamientos.</li>
 * </ul>
 */
@EventBusSubscriber(modid = DraxAtomic.MOD_ID)
public final class Grimoires {
    private Grimoires() {}

    private static final Map<MagicState.School, DeferredHolder<Item, Item>> COMMON = new EnumMap<>(MagicState.School.class);
    private static final Map<MagicState.School, DeferredHolder<Item, Item>> RARE = new EnumMap<>(MagicState.School.class);

    static {
        for (MagicState.School school : MagicState.School.values()) {
            if (school == MagicState.School.BLOOD) continue;
            COMMON.put(school, register("grimoire_" + school.id(), school, GrimoireItem.Rarity.COMMON));
            RARE.put(school, register("grimoire_" + school.id() + "_rare", school, GrimoireItem.Rarity.RARE));
        }
    }

    public static final DeferredHolder<Item, Item> FORBIDDEN = register("grimoire_forbidden", null, GrimoireItem.Rarity.FORBIDDEN);

    /** Grimorios elementales: uno por elemento y uno que enseña un elemento al azar. */
    private static final Map<Element, DeferredHolder<Item, Item>> ELEMENTAL = new EnumMap<>(Element.class);

    static {
        for (Element element : Element.values()) {
            if (element.fused()) continue;
            ELEMENTAL.put(element, DraxAtomic.ITEMS.registerItem("grimoire_" + element.id() + "_element",
                    properties -> new GrimoireItem(properties.stacksTo(16).rarity(net.minecraft.world.item.Rarity.RARE), element)));
        }
    }

    public static final DeferredHolder<Item, Item> ELEMENTAL_RANDOM = DraxAtomic.ITEMS.registerItem("grimoire_elemental",
            properties -> new GrimoireItem(properties.stacksTo(16).rarity(net.minecraft.world.item.Rarity.UNCOMMON), (Element) null));

    public static Item elemental(Element element) {
        return ELEMENTAL.get(element).value();
    }

    /** Si el jugador ya recibió el grimorio de inicio. */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> STARTER = Mana.ATTACHMENTS.register("starter_grimoire",
            () -> AttachmentType.builder(() -> false).serialize(Codec.BOOL.fieldOf("value")).copyOnDeath().build());

    private static DeferredHolder<Item, Item> register(String id, MagicState.School school, GrimoireItem.Rarity rarity) {
        net.minecraft.world.item.Rarity shown = switch (rarity) {
            case COMMON, ANY -> net.minecraft.world.item.Rarity.UNCOMMON;
            case RARE, ELEMENT -> net.minecraft.world.item.Rarity.RARE;
            case FORBIDDEN -> net.minecraft.world.item.Rarity.EPIC;
        };
        return DraxAtomic.ITEMS.registerItem(id, properties -> new GrimoireItem(properties.stacksTo(16).rarity(shown), school, rarity));
    }

    static void init() {}

    public static Item common(MagicState.School school) {
        return COMMON.get(school).value();
    }

    public static Item rare(MagicState.School school) {
        return RARE.get(school).value();
    }

    /** Todos los grimorios nuevos (pestaña creativa, prueba automática). */
    static List<Item> all() {
        List<Item> list = new ArrayList<>();
        for (MagicState.School school : COMMON.keySet()) {
            list.add(common(school));
            list.add(rare(school));
        }
        list.add(FORBIDDEN.value());
        list.add(ELEMENTAL_RANDOM.value());
        for (Element element : Element.values()) if (!element.fused()) list.add(elemental(element));
        return list;
    }

    static MagicState.School randomSchool(RandomSource random) {
        List<MagicState.School> schools = new ArrayList<>(COMMON.keySet());
        return schools.get(random.nextInt(schools.size()));
    }

    // ---------------------------------------------------------------- grimorio de inicio

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // Afinidad elemental de nacimiento (también para los jugadores de antes).
        MagicState st = Magic.state(player);
        if (st.affinity() < 0) {
            Element born = Element.randomAffinity(player.getRandom());
            st = st.withAffinity(born);
            if (st.masteryXp(born) < Mastery.xpFor(Mastery.COMBO_LEVEL)) st = st.withMastery(born.key(), Mastery.xpFor(Mastery.COMBO_LEVEL));
            Magic.setState(player, st);
            player.sendSystemMessage(Component.translatable("message.draxatomic.affinity",
                    Component.translatable("element.draxatomic." + born.id()).withColor(born.color())).withStyle(ChatFormatting.LIGHT_PURPLE));
        }
        if (!AtomicConfig.starterGrimoire()) return;
        if (player.getData(STARTER)) return;
        player.setData(STARTER, true);
        // Solo a quien empieza sin hechizos (los mundos anteriores a los grimorios ya los saben todos).
        if (Magic.state(player).learned() != 0) return;
        give(player, new ItemStack(common(randomSchool(player.getRandom()))));
        player.sendSystemMessage(Component.translatable("message.draxatomic.starter_grimoire").withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    private static void give(Player player, ItemStack stack) {
        if (!player.getInventory().add(stack)) player.drop(stack, false);
    }

    // ---------------------------------------------------------------- botín

    @SubscribeEvent
    public static void onKill(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer)) return;
        LivingEntity dead = event.getEntity();
        if (!(dead.level() instanceof ServerLevel level)) return;
        RandomSource r = level.getRandom();
        float m = AtomicConfig.grimoireDrops();
        Item drop = null;
        if (dead instanceof FoeEntity foe) {
            drop = switch (foe.foe()) {
                case CHILD_1 -> r.nextFloat() < 0.12F * m ? rare(MagicState.School.SHADOW)
                        : r.nextFloat() < 0.15F * m ? common(MagicState.School.SHADOW) : null;
                case CHILD_2, CHILD_3 -> r.nextFloat() < 0.06F * m ? common(MagicState.School.SHADOW) : null;
                case POSSESSED -> r.nextFloat() < 0.08F * m ? common(MagicState.School.MANA) : null;
                default -> null;
            };
        } else if (dead instanceof CultistEntity) {
            if (r.nextFloat() < 0.03F * m) drop = common(MagicState.School.MANA);
        } else if (dead instanceof BeastEntity beast) {
            drop = switch (beast.beast()) {
                case SLIME_GOLEM -> r.nextFloat() < 0.05F * m ? common(MagicState.School.SLIME) : null;
                case MANA_WRAITH -> r.nextFloat() < 0.10F * m ? common(MagicState.School.MANA) : null;
                case SHADOW_BEAST -> r.nextFloat() < 0.05F * m ? common(MagicState.School.SHADOW) : null;
                case CHIMERA_ALPHA -> FORBIDDEN.value();
                default -> null;
            };
            if (beast.beast() == BeastEntity.Beast.CHIMERA_ALPHA) {
                dead.spawnAtLocation(level, new ItemStack(rare(randomSchool(r))));
            }
        } else if (dead instanceof RoundsKnightEntity knight) {
            drop = knight.rank() == RoundsKnightEntity.Rank.VOID ? FORBIDDEN.value()
                    : r.nextFloat() < 0.5F * m ? rare(randomSchool(r)) : null;
        } else if (dead instanceof BloodLordEntity || dead instanceof AuroraEntity) {
            if (r.nextFloat() < 0.5F * m) drop = rare(randomSchool(r));
        }
        if (drop != null) dead.spawnAtLocation(level, new ItemStack(drop));
        Item elemental = elementalDrop(dead, r, m);
        if (elemental != null) dead.spawnAtLocation(level, new ItemStack(elemental));
    }

    /** Grimorios elementales: cada enemigo suelta el de su naturaleza; los jefes, uno al azar. */
    private static Item elementalDrop(LivingEntity dead, RandomSource r, float m) {
        String t = BuiltInRegistries.ENTITY_TYPE.getKey(dead.getType()).toString();
        Element el = null;
        float chance = 0;
        if (t.equals("minecraft:blaze") || t.equals("minecraft:magma_cube")) { el = Element.FIRE; chance = 0.05F; }
        else if (t.equals("minecraft:drowned")) { el = Element.WATER; chance = 0.03F; }
        else if (t.equals("minecraft:guardian") || t.equals("minecraft:elder_guardian")) { el = Element.WATER; chance = t.equals("minecraft:elder_guardian") ? 1.0F : 0.08F; }
        else if (t.equals("minecraft:ravager")) { el = Element.EARTH; chance = 0.25F; }
        else if (t.equals("minecraft:breeze") || t.equals("minecraft:phantom")) { el = Element.WIND; chance = t.equals("minecraft:breeze") ? 0.10F : 0.03F; }
        else if (t.equals("minecraft:creeper")) { el = Element.LIGHTNING; chance = 0.02F; }
        else if (t.equals("minecraft:cave_spider") || t.equals("minecraft:witch")) { el = Element.POISON; chance = t.equals("minecraft:witch") ? 0.08F : 0.03F; }
        else if (t.equals("minecraft:wither_skeleton")) { el = Element.WITHER; chance = 0.04F; }
        else if (t.equals("minecraft:wither")) { el = Element.WITHER; chance = 1.0F; }
        else if (t.equals("minecraft:enderman")) { el = Element.VOID; chance = 0.03F; }
        else if (t.equals("minecraft:shulker")) { el = Element.GRAVITY; chance = 0.08F; }
        else if (t.equals("minecraft:ender_dragon")) { el = Element.AETHER; chance = 1.0F; }
        else if (t.equals("minecraft:evoker")) { chance = 0.25F; }
        else if (dead instanceof BeastEntity b) {
            switch (b.beast()) {
                case SHADOW_BEAST -> { el = Element.SHADOW; chance = 0.08F; }
                case SLIME_GOLEM -> { el = Element.SLIME; chance = 0.05F; }
                case MANA_WRAITH -> { el = Element.AETHER; chance = 0.10F; }
                case CHIMERA_ALPHA -> chance = 1.0F;
                default -> {}
            }
        } else if (dead instanceof AuroraEntity) { el = Element.LIGHT; chance = 1.0F; }
        else if (dead instanceof RoundsKnightEntity k) {
            el = switch (k.rank()) {
                case FLAME -> Element.FIRE;
                case FROST -> Element.WATER;
                case VOID -> Element.GRAVITY;
                default -> Element.LIGHT;
            };
            chance = 0.6F;
        } else if (dead instanceof BloodLordEntity) { chance = 0.6F; }
        if (chance <= 0 || r.nextFloat() >= Math.min(1.0F, chance * m)) return null;
        return el == null ? ELEMENTAL_RANDOM.value() : elemental(el);
    }
}
