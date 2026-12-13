package com.draxer.atomic;

import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;

/** Accesos directos del personaje, guardados por ID de hechizo. */
final class MagicFavorites {
    static final int SLOTS = 4;
    static final int EMPTY = -1;
    static final int WEAVE_OFFSET = 100;
    private static final String WEAVE_PREFIX = "weave:";
    private static final DeferredHolder<AttachmentType<?>, AttachmentType<List<String>>> SAVED =
            Mana.ATTACHMENTS.register("magic_favorites", () -> AttachmentType.<List<String>>builder(() -> List.of())
                    .serialize(Codec.STRING.listOf(0, SLOTS).fieldOf("slots")).copyOnDeath().build());

    private MagicFavorites() {}

    static void init() {}

    static List<Integer> sync(ServerPlayer player) {
        return player.getData(SAVED).stream().map(MagicFavorites::decode).toList();
    }

    private static int decode(String id) {
        for (MagicState.Spell spell : MagicState.Spell.values()) {
            if (spell.id().equals(id)) return spell.ordinal();
        }
        for (int slot = 0; slot < SpellWeaver.SLOTS; slot++) {
            if (id.equals(WEAVE_PREFIX + slot)) return WEAVE_OFFSET + slot;
        }
        return EMPTY;
    }

    private static boolean available(ServerPlayer player, int choice) {
        if (choice >= 0 && choice < MagicState.Spell.values().length) {
            return Magic.knows(player, MagicState.Spell.values()[choice]);
        }
        if (choice < WEAVE_OFFSET || choice >= WEAVE_OFFSET + SpellWeaver.SLOTS) return false;
        int slot = choice - WEAVE_OFFSET;
        MagicState state = Magic.state(player);
        return state.wovenSize(slot) >= 2
                && state.woven(slot).stream().allMatch(spell -> Magic.knows(player, spell))
                && (player.isCreative() || state.wovenElements(slot).stream().allMatch(state::knows));
    }

    static void assign(ServerPlayer player, int slot, int choice) {
        if (slot < 0 || slot >= SLOTS || (choice != EMPTY && !available(player, choice))) return;
        List<String> saved = new ArrayList<>(player.getData(SAVED));
        while (saved.size() <= slot) saved.add("");
        String id = "";
        if (choice >= WEAVE_OFFSET) id = WEAVE_PREFIX + (choice - WEAVE_OFFSET);
        else if (choice != EMPTY) id = MagicState.Spell.values()[choice].id();
        if (saved.get(slot).equals(id)) return;
        saved.set(slot, id);
        player.setData(SAVED, List.copyOf(saved));
        Magic.sync(player);
    }

    static void clearWeave(ServerPlayer player, int slot) {
        String id = WEAVE_PREFIX + slot;
        List<String> saved = player.getData(SAVED);
        if (saved.contains(id)) player.setData(SAVED, saved.stream().map(value -> value.equals(id) ? "" : value).toList());
    }

    static void select(ServerPlayer player, int slot) {
        List<String> saved = player.getData(SAVED);
        if (slot < 0 || slot >= SLOTS) return;
        int choice = slot < saved.size() ? decode(saved.get(slot)) : EMPTY;
        if (!available(player, choice)) {
            player.sendOverlayMessage(Component.translatable("gui.draxatomic.favorites.unavailable"));
            return;
        }
        MagicState state = Magic.state(player);
        Component name;
        if (choice >= WEAVE_OFFSET) {
            int weave = choice - WEAVE_OFFSET;
            name = SpellWeaver.name(state.woven(weave), state.wovenElements(weave));
            state = state.withWeave(weave);
        } else {
            name = Component.translatable("spell.draxatomic." + MagicState.Spell.values()[choice].id());
            state = state.withSpell(choice);
        }
        Magic.selectWithStoppedChannel(player, state);
        player.sendOverlayMessage(Component.translatable("gui.draxatomic.favorites.selected", slot + 1, name));
    }
}
