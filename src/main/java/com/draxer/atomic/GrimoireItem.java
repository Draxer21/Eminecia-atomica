package com.draxer.atomic;

import java.util.Arrays;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

public final class GrimoireItem extends Item {
    public GrimoireItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer reader) {
            var unknown = Arrays.stream(MagicState.Spell.values())
                    .filter(spell -> !spell.blood() && (Magic.state(reader).learned() & spell.bit()) == 0)
                    .toList();
            if (unknown.isEmpty()) return InteractionResult.PASS;
            Magic.learn(reader, unknown.get(reader.getRandom().nextInt(unknown.size())));
            reader.getItemInHand(hand).consume(1, reader);
        }
        return InteractionResult.SUCCESS;
    }
}
