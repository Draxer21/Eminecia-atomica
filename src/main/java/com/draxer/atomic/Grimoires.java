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

    /** Si el jugador ya recibió el grimorio de inicio. */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> STARTER = Mana.ATTACHMENTS.register("starter_grimoire",
            () -> AttachmentType.builder(() -> false).serialize(Codec.BOOL.fieldOf("value")).copyOnDeath().build());

    private static DeferredHolder<Item, Item> register(String id, MagicState.School school, GrimoireItem.Rarity rarity) {
        net.minecraft.world.item.Rarity shown = switch (rarity) {
            case COMMON, ANY -> net.minecraft.world.item.Rarity.UNCOMMON;
            case RARE -> net.minecraft.world.item.Rarity.RARE;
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
        return list;
    }

    static MagicState.School randomSchool(RandomSource random) {
        List<MagicState.School> schools = new ArrayList<>(COMMON.keySet());
        return schools.get(random.nextInt(schools.size()));
    }

    // ---------------------------------------------------------------- grimorio de inicio

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !AtomicConfig.starterGrimoire()) return;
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
    }
}
