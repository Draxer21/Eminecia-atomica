package com.draxer.atomic;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

/** Elige un espacio y asigna uno de los hechizos aprendidos o tejidos. */
final class FavoritesScreen extends Screen {
    private static final String KEY = "gui.draxatomic.favorites.";
    private int slot;
    private int page;
    private MagicPayloads.Knowledge knowledge;
    private int pages;

    FavoritesScreen() {
        super(Component.translatable(KEY + "title"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (!MagicPayloads.Knowledge.latest.equals(knowledge)) rebuild();
    }

    @Override
    protected void init() {
        rebuild();
    }

    private int panelWidth() {
        return Math.min(width - 16, 360);
    }

    private void rebuild() {
        clearWidgets();
        knowledge = MagicPayloads.Knowledge.latest;
        int panel = panelWidth();
        int left = (width - panel) / 2;
        int slotWidth = panel / MagicFavorites.SLOTS;
        for (int i = 0; i < MagicFavorites.SLOTS; i++) {
            int index = i;
            Component shortcut = MagicClient.FAVORITE_KEYS[i].getTranslatedKeyMessage();
            Component label = Component.literal((i == slot ? "▸ " : "") + (i + 1) + " · ").append(shortcut);
            button(label, left + i * slotWidth, 31, slotWidth - 3, () -> {
                slot = index;
                rebuild();
            });
        }

        List<Integer> choices = new ArrayList<>();
        for (MagicState.Spell spell : MagicState.Spell.values()) {
            if (spell.ordinal() < knowledge.mastery().size() && knowledge.knows(spell)) choices.add(spell.ordinal());
        }
        for (int weave = 0; weave < SpellWeaver.SLOTS; weave++) {
            if (knowledge.woven(weave).size() + knowledge.wovenElements(weave).size() >= 2) {
                choices.add(MagicFavorites.WEAVE_OFFSET + weave);
            }
        }
        int rows = Math.max(1, (height - 110) / 22);
        pages = Math.max(1, (choices.size() + rows - 1) / rows);
        page = Math.min(page, pages - 1);
        for (int i = page * rows; i < Math.min(choices.size(), (page + 1) * rows); i++) {
            int choice = choices.get(i);
            button(fit(name(choice), panel - 12), left, 70 + (i % rows) * 22, panel,
                    () -> assign(choice));
        }
        int footer = height - 26;
        button(Component.literal("‹"), left, footer, 22, () -> {
            page--;
            rebuild();
        }).active = page > 0;
        button(Component.literal("›"), left + panel - 22, footer, 22, () -> {
            page++;
            rebuild();
        }).active = page + 1 < pages;
        int actionWidth = (panel - 58) / 2;
        boolean assigned = assignedChoice() != MagicFavorites.EMPTY;
        button(Component.translatable(KEY + "clear"), left + 26, footer, actionWidth,
                () -> assign(MagicFavorites.EMPTY)).active = assigned;
        button(Component.translatable(KEY + "equip"), left + 32 + actionWidth, footer, actionWidth, () -> {
            ClientPacketDistributor.sendToServer(new MagicPayloads.Action(MagicPayloads.SELECT_FAVORITE, slot));
            onClose();
        }).active = assigned;
    }

    private Button button(Component label, int x, int y, int width, Runnable action) {
        return addRenderableWidget(Button.builder(label, ignored -> action.run()).bounds(x, y, width, 20).build());
    }

    private void assign(int choice) {
        ClientPacketDistributor.sendToServer(new MagicPayloads.FavoriteAssignment(slot, choice));
    }

    private int assignedChoice() {
        return slot < knowledge.favorites().size() ? knowledge.favorites().get(slot) : MagicFavorites.EMPTY;
    }

    private Component name(int choice) {
        if (choice >= MagicFavorites.WEAVE_OFFSET) {
            int weave = choice - MagicFavorites.WEAVE_OFFSET;
            return SpellWeaver.name(knowledge.woven(weave), knowledge.wovenElements(weave));
        }
        if (choice == MagicFavorites.EMPTY) return Component.translatable(KEY + "empty");
        return Component.translatable("spell.draxatomic." + MagicState.Spell.values()[choice].id());
    }

    private Component fit(Component text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        return Component.literal(font.plainSubstrByWidth(text.getString(), maxWidth - font.width("…")) + "…");
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xE0100818);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        graphics.centeredText(font, title, width / 2, 9, 0xFFD9B8FF);
        Component current = Component.translatable(KEY + "slot", slot + 1, name(assignedChoice()));
        graphics.centeredText(font, fit(current, panelWidth()), width / 2, 56, 0xFFECE0FA);
        if (pages > 1) graphics.centeredText(font, Component.literal((page + 1) + " / " + pages),
                width / 2, height - 38, 0xFFB3A0C9);
    }
}
