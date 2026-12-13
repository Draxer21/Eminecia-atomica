package com.draxer.atomic;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

final class ProjectionControlScreen extends Screen {
    private static final String KEY = "gui.draxatomic.control.";
    private final Screen parent;
    private final Button[] buttons = new Button[ProjectionControl.values().length];

    ProjectionControlScreen(Screen parent) {
        super(Component.translatable(KEY + "title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int panel = Math.min(260, width - 20);
        for (ProjectionControl choice : ProjectionControl.values()) {
            int index = choice.ordinal();
            buttons[index] = addRenderableWidget(Button.builder(Component.translatable(KEY + choice.id),
                            ignored -> ClientPacketDistributor.sendToServer(new MagicPayloads.Action(MagicPayloads.SELECT_CONTROL, index)))
                    .bounds((width - panel) / 2, 52 + index * 24, panel, 20)
                    .tooltip(Tooltip.create(Component.translatable(KEY + choice.id + ".desc"))).build());
        }
        tick();
    }

    @Override
    public void tick() {
        MagicPayloads.Knowledge knowledge = MagicPayloads.Knowledge.latest;
        boolean unlocked = Mastery.level(knowledge.masteryXp(MagicState.Spell.PROJECTION)) >= Mastery.MAX_LEVEL;
        for (ProjectionControl choice : ProjectionControl.values()) {
            Button button = buttons[choice.ordinal()];
            boolean selected = knowledge.projectionControl() == choice.ordinal();
            Component label = Component.translatable(KEY + choice.id);
            button.setMessage(selected ? Component.literal("✓ ").append(label) : label);
            button.active = unlocked && !selected;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xE0100818);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        graphics.centeredText(font, title, width / 2, 14, 0xFFD9B8FF);
        int level = Mastery.level(MagicPayloads.Knowledge.latest.masteryXp(MagicState.Spell.PROJECTION));
        graphics.centeredText(font, Component.translatable(KEY + "mastery", level, Mastery.MAX_LEVEL),
                width / 2, 32, 0xFFECE0FA);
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
