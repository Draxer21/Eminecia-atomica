package com.draxer.atomic;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

/**
 * Grimorios: al leerlos (clic derecho) enseñan un hechizo que aún no conoces y se gastan.
 *
 * <ul>
 *   <li>{@link Rarity#ANY} — el "Grimorio por descifrar" original: cualquier hechizo (menos los de sangre).</li>
 *   <li>{@link Rarity#COMMON} / {@link Rarity#RARE} — de una escuela: hechizos básicos / avanzados.</li>
 *   <li>{@link Rarity#FORBIDDEN} — no enseña hechizos: hace más estable el tejido de hechizos (hasta 5 veces).</li>
 * </ul>
 *
 * Si ya sabes todo lo que podría enseñarte, no se pierde: se convierte en maestría de esos hechizos.
 * La magia de sangre no se aprende con grimorios (hace falta la Sangre de Crimson).
 */
public final class GrimoireItem extends Item {
    public enum Rarity {
        ANY(120), COMMON(150), RARE(400), FORBIDDEN(600), ELEMENT(200);

        /** Maestría que da si ya no queda nada por aprender. */
        final int masteryValue;

        Rarity(int masteryValue) {
            this.masteryValue = masteryValue;
        }
    }

    private final MagicState.School school;
    private final Rarity rarity;
    /** Grimorios elementales: el elemento que enseña (null = uno al azar que no conozcas). */
    private final Element element;

    /** El grimorio original, sin escuela. */
    public GrimoireItem(Properties properties) {
        this(properties, null, Rarity.ANY);
    }

    public GrimoireItem(Properties properties, MagicState.School school, Rarity rarity) {
        super(properties);
        this.school = school;
        this.rarity = rarity;
        this.element = null;
    }

    /** Grimorio elemental. */
    public GrimoireItem(Properties properties, Element element) {
        super(properties);
        this.school = null;
        this.rarity = Rarity.ELEMENT;
        this.element = element;
    }

    public Element element() {
        return element;
    }

    public MagicState.School school() {
        return school;
    }

    public Rarity rarity() {
        return rarity;
    }

    /** Hechizos que podría enseñar este grimorio (conocidos o no). */
    public List<MagicState.Spell> teaches() {
        return Arrays.stream(MagicState.Spell.values())
                .filter(spell -> !spell.blood())
                .filter(spell -> school == null || spell.school() == school)
                .filter(spell -> switch (rarity) {
                    case ANY -> true;
                    case COMMON -> spell.tier() == MagicState.Tier.BASIC;
                    case RARE -> spell.tier() == MagicState.Tier.ADVANCED;
                    case FORBIDDEN, ELEMENT -> false;
                })
                .toList();
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer reader) {
            if (!read(reader)) return InteractionResult.PASS;
            reader.getItemInHand(hand).consume(1, reader);
            level.playSound(null, reader.getX(), reader.getY(), reader.getZ(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 1.0F, 0.8F);
            level.playSound(null, reader.getX(), reader.getY(), reader.getZ(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1.0F, 1.0F);
        }
        return InteractionResult.SUCCESS;
    }

    /** Lee el grimorio. Devuelve false si no sirvió de nada (y no se gasta). */
    boolean read(ServerPlayer reader) {
        if (rarity == Rarity.ELEMENT) return readElement(reader);
        if (rarity == Rarity.FORBIDDEN) {
            // Saber prohibido: el tejido de hechizos se vuelve más estable.
            MagicState st = Magic.state(reader);
            if (st.stability() < SpellWeaver.MAX_STABILITY) {
                Magic.setState(reader, st.withStability(st.stability() + 1));
                reader.sendSystemMessage(Component.translatable("message.draxatomic.grimoire_stability", st.stability() + 1, SpellWeaver.MAX_STABILITY)
                        .withStyle(ChatFormatting.DARK_PURPLE));
                return true;
            }
            return toMastery(reader, Arrays.stream(MagicState.Spell.values()).filter(s -> Magic.knows(reader, s)).toList());
        }
        List<MagicState.Spell> pool = teaches();
        var unknown = pool.stream().filter(spell -> !Magic.state(reader).knows(spell)).toList();
        if (unknown.isEmpty() && rarity == Rarity.RARE) {
            // Un raro también enseña los básicos de su escuela que te falten.
            unknown = Arrays.stream(MagicState.Spell.values())
                    .filter(spell -> spell.school() == school && !Magic.state(reader).knows(spell)).toList();
        }
        if (!unknown.isEmpty()) {
            MagicState.Spell learned = unknown.get(reader.getRandom().nextInt(unknown.size()));
            Magic.learn(reader, learned);
            reader.sendSystemMessage(Component.translatable("message.draxatomic.grimoire_learned",
                    Component.translatable("spell.draxatomic." + learned.id()).withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD))
                    .withStyle(ChatFormatting.GRAY));
            Achievements.grant(reader, "first_grimoire");
            return true;
        }
        return toMastery(reader, pool);
    }

    /** Grimorio elemental: enseña su elemento (o uno al azar); si ya lo sabes, da maestría en él. */
    private boolean readElement(ServerPlayer reader) {
        MagicState st = Magic.state(reader);
        Element learn = element;
        if (learn == null) {
            var unknown = Arrays.stream(Element.values()).filter(e -> !e.fused() && !st.knows(e)).toList();
            if (unknown.isEmpty()) {
                var known = Arrays.stream(Element.values()).filter(e -> st.knows(e) && Mastery.level(reader, e) < Mastery.MAX_LEVEL).toList();
                if (known.isEmpty()) return false;
                Element e = known.get(reader.getRandom().nextInt(known.size()));
                Mastery.add(reader, e, rarity.masteryValue);
                return true;
            }
            learn = unknown.get(reader.getRandom().nextInt(unknown.size()));
        }
        if (st.knows(learn)) {
            if (Mastery.level(reader, learn) >= Mastery.MAX_LEVEL) {
                reader.sendOverlayMessage(Component.translatable("message.draxatomic.grimoire_nothing").withStyle(ChatFormatting.GRAY));
                return false;
            }
            Mastery.add(reader, learn, rarity.masteryValue);
            reader.sendSystemMessage(Component.translatable("message.draxatomic.grimoire_mastery", rarity.masteryValue).withStyle(ChatFormatting.LIGHT_PURPLE));
            return true;
        }
        Magic.setState(reader, st.withElement(learn));
        reader.sendSystemMessage(Component.translatable("message.draxatomic.element_learned",
                Component.translatable("element.draxatomic." + learn.id()).withColor(learn.color())).withStyle(ChatFormatting.GRAY));
        Achievements.grant(reader, "first_element");
        return true;
    }

    /** Grimorio repetido: su conocimiento se reparte como maestría. */
    private boolean toMastery(ServerPlayer reader, List<MagicState.Spell> pool) {
        var known = pool.stream().filter(s -> Magic.knows(reader, s) && Mastery.level(reader, s) < Mastery.MAX_LEVEL).toList();
        if (known.isEmpty()) {
            reader.sendOverlayMessage(Component.translatable("message.draxatomic.grimoire_nothing").withStyle(ChatFormatting.GRAY));
            return false;
        }
        int each = Math.max(20, rarity.masteryValue / known.size());
        for (MagicState.Spell spell : known) Mastery.add(reader, spell, each);
        reader.sendSystemMessage(Component.translatable("message.draxatomic.grimoire_mastery", rarity.masteryValue)
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        return true;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display,
                                Consumer<Component> tooltip, TooltipFlag flag) {
        if (school != null) {
            tooltip.accept(Component.translatable("school.draxatomic." + school.id()).withColor(school.color()));
        }
        if (element != null) {
            tooltip.accept(Component.translatable("element.draxatomic." + element.id()).withColor(element.color()));
        }
        tooltip.accept(Component.translatable("tooltip.draxatomic.grimoire." + rarity.name().toLowerCase()).withStyle(ChatFormatting.GRAY));
    }
}
