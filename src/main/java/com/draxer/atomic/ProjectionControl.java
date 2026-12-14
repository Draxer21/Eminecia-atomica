package com.draxer.atomic;

import com.mojang.serialization.Codec;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;

enum ProjectionControl {
    STANDARD("standard"),
    RESERVE("reserve"),
    GUIDANCE("guidance");

    private static final DeferredHolder<AttachmentType<?>, AttachmentType<String>> SAVED =
            Mana.ATTACHMENTS.register("projection_control", () -> AttachmentType.builder(() -> STANDARD.id)
                    .serialize(Codec.STRING.fieldOf("technique")).copyOnDeath().build());

    final String id;

    ProjectionControl(String id) {
        this.id = id;
    }

    static void init() {}

    private static boolean unlocked(ServerPlayer player) {
        return Magic.knows(player, MagicState.Spell.PROJECTION)
                && Mastery.level(player, MagicState.Spell.PROJECTION) >= Mastery.MAX_LEVEL;
    }

    static ProjectionControl get(ServerPlayer player) {
        if (!unlocked(player)) return STANDARD;
        String id = player.getData(SAVED);
        for (ProjectionControl choice : values()) {
            if (choice.id.equals(id)) return choice;
        }
        return STANDARD;
    }

    static void select(ServerPlayer player, int index) {
        if (index < 0 || index >= values().length || !unlocked(player)) return;
        ProjectionControl choice = values()[index];
        if (get(player) == choice) return;
        player.setData(SAVED, choice.id);
        Magic.selectWithStoppedChannel(player, Magic.state(player));
    }
}
