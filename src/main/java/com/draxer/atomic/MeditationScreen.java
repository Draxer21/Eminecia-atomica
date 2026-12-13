package com.draxer.atomic;

import java.util.Arrays;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

final class MeditationScreen extends Screen {
    private static final String KEY = "gui.draxatomic.meditation.";
    private final Screen parent;
    private List<MagicState.Spell> known = List.of();
    private MagicState.Spell selected;
    private Button previous;
    private Button next;
    private Button train;
    private Button clear;

    MeditationScreen(Screen parent) {
        super(Component.translatable(KEY + "title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int center = width / 2;
        previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> move(-1))
                .bounds(center - 116, 47, 20, 20).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), button -> move(1))
                .bounds(center + 96, 47, 20, 20).build());
        train = addRenderableWidget(Button.builder(Component.translatable(KEY + "train"), button -> {
            if (selected != null) send(selected.ordinal());
        }).bounds(center - 106, 112, 104, 20).build());
        clear = addRenderableWidget(Button.builder(Component.translatable(KEY + "clear"), button -> send(-1))
                .bounds(center + 2, 112, 104, 20).build());
        tick();
    }

    private void move(int step) {
        if (known.isEmpty()) return;
        selected = known.get(Math.floorMod(known.indexOf(selected) + step, known.size()));
        updateButtons(MagicPayloads.Knowledge.latest.meditationFocus());
    }

    private static void send(int focus) {
        ClientPacketDistributor.sendToServer(new MagicPayloads.Action(MagicPayloads.SELECT_MEDITATION_FOCUS, focus));
    }

    @Override
    public void tick() {
        MagicPayloads.Knowledge knowledge = MagicPayloads.Knowledge.latest;
        known = knowledge.mastery().isEmpty() ? List.of()
                : Arrays.stream(MagicState.Spell.values()).filter(knowledge::knows).toList();
        int focus = knowledge.meditationFocus();
        if (selected == null || !known.contains(selected)) {
            selected = known.stream().filter(spell -> spell.ordinal() == focus).findFirst()
                    .orElse(known.isEmpty() ? null : known.getFirst());
        }
        updateButtons(focus);
    }

    private void updateButtons(int focus) {
        previous.active = next.active = known.size() > 1;
        train.active = selected != null && selected.ordinal() != focus;
        clear.active = focus >= 0;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xE0100818);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        int center = width / 2;
        graphics.centeredText(font, title, center, 14, 0xFFD9B8FF);
        MagicPayloads.Knowledge knowledge = MagicPayloads.Knowledge.latest;
        MagicState.Spell focus = known.stream().filter(spell -> spell.ordinal() == knowledge.meditationFocus())
                .findFirst().orElse(null);
        Component active = focus == null ? Component.translatable(KEY + "no_focus")
                : Component.translatable(KEY + "focus", name(focus));
        graphics.centeredText(font, active, center, 31, 0xFFB8F5C4);
        if (selected == null) {
            graphics.centeredText(font, Component.translatable(KEY + "no_spells"), center, 53, 0xFFECE0FA);
        } else {
            graphics.centeredText(font, name(selected), center, 53, 0xFFECE0FA);
            int xp = knowledge.masteryXp(selected);
            int goal = Mastery.xpFor(Mastery.MAX_LEVEL);
            int remaining = Math.max(0, goal - xp);
            graphics.centeredText(font, Component.translatable(KEY + "progress", Mastery.level(xp), Mastery.MAX_LEVEL,
                    Math.min(xp, goal), goal), center, 74, 0xFFECE0FA);
            String technique = switch (selected) {
                case PROJECTION -> "projection";
                case COUNTER -> "counter";
                default -> null;
            };
            Component status = technique != null
                    ? Component.translatable(KEY + (remaining == 0 ? "unlocked" : "remaining"),
                            Component.translatable(KEY + technique), remaining)
                    : Component.translatable(KEY + (remaining == 0 ? "maximum" : "mastery_remaining"), remaining);
            graphics.centeredText(font, status, center, 91, remaining == 0 ? 0xFFB8F5C4 : 0xFFFFD54A);
        }
        graphics.centeredText(font, Component.translatable(KEY + "hint"), center, 141, 0xFFB8AEC8);
    }

    private static Component name(MagicState.Spell spell) {
        return Component.translatable("spell.draxatomic." + spell.id());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
