package com.draxer.atomic;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

/**
 * Telar de hechizos (desde la pantalla K): eliges un espacio, sumas hechizos en orden (clic en la
 * lista de la derecha), quitas piezas (clic en el tejido) y guardas. Muestra la forma, las runas,
 * cuántas piezas aguantas, la probabilidad de éxito y el costo aproximado.
 */
public final class WeaveScreen extends Screen {
    private static final int TOP = 56;
    private static final int ROW = 13;
    private final Screen parent;
    private int slot;
    private final List<MagicState.Spell> draft = new ArrayList<>();

    public WeaveScreen(Screen parent) {
        super(Component.translatable("gui.draxatomic.weave.title"));
        this.parent = parent;
        MagicPayloads.Knowledge k = MagicPayloads.Knowledge.latest;
        this.slot = Math.max(0, k.weave());
        load();
    }

    private void load() {
        draft.clear();
        draft.addAll(MagicPayloads.Knowledge.latest.woven(slot));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        net.minecraft.client.Minecraft.getInstance().gui.setScreen(parent);
    }

    private int colA() {
        return this.width / 2 - 245;
    }

    private int colB() {
        return this.width / 2 - 80;
    }

    private int colC() {
        return this.width / 2 + 95;
    }

    private int buttonsY() {
        return TOP + MAX_ROWS * ROW + 8;
    }

    private static final int MAX_ROWS = SpellWeaver.MAX_PARTS;

    private static final String[] BUTTONS = {"gui.draxatomic.weave.save", "gui.draxatomic.weave.clear", "gui.draxatomic.weave.use"};

    private int buttonX(int i) {
        return colB() + i * 55;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x();
        double my = event.y();
        // Espacios.
        for (int i = 0; i < SpellWeaver.SLOTS; i++) {
            int y = TOP + i * ROW;
            if (mx >= colA() && mx < colA() + 150 && my >= y && my < y + 11) {
                slot = i;
                load();
                return true;
            }
        }
        // Piezas del tejido (clic = quitar).
        for (int i = 0; i < draft.size(); i++) {
            int y = TOP + i * ROW;
            if (mx >= colB() && mx < colB() + 160 && my >= y && my < y + 11) {
                draft.remove(i);
                return true;
            }
        }
        // Hechizos conocidos (clic = sumar).
        MagicPayloads.Knowledge k = MagicPayloads.Knowledge.latest;
        MagicState.Spell[] spells = MagicState.Spell.values();
        for (int i = 0; i < spells.length; i++) {
            int y = TOP + i * 12;
            if (mx >= colC() && mx < colC() + 150 && my >= y && my < y + 11) {
                if (k.knows(spells[i]) && !draft.contains(spells[i]) && draft.size() < SpellWeaver.MAX_PARTS) draft.add(spells[i]);
                return true;
            }
        }
        // Botones.
        for (int b = 0; b < BUTTONS.length; b++) {
            if (mx >= buttonX(b) && mx < buttonX(b) + 52 && my >= buttonsY() && my < buttonsY() + 14) {
                switch (b) {
                    case 0 -> {
                        if (draft.size() >= 2) send(draft);
                    }
                    case 1 -> {
                        draft.clear();
                        send(draft);
                    }
                    case 2 -> {
                        if (draft.size() >= 2) {
                            send(draft);
                            ClientPacketDistributor.sendToServer(new MagicPayloads.Action(MagicPayloads.SELECT, 100 + slot));
                        }
                    }
                    default -> {}
                }
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void send(List<MagicState.Spell> parts) {
        ClientPacketDistributor.sendToServer(new MagicPayloads.Weave(slot, parts.stream().map(Enum::ordinal).toList()));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractRenderState(graphics, mouseX, mouseY, a);
        graphics.fill(0, 0, this.width, this.height, 0xC0100818);
        MagicPayloads.Knowledge k = MagicPayloads.Knowledge.latest;
        List<Component> tip = new ArrayList<>();

        graphics.centeredText(this.font, this.title, this.width / 2, 10, 0xFFE8D0FF);
        Component name = draft.isEmpty() ? Component.translatable("gui.draxatomic.weave.pick") : SpellWeaver.name(draft);
        graphics.centeredText(this.font, name, this.width / 2, 26, 0xFFFFD54A);

        // Espacios guardados.
        graphics.text(this.font, Component.translatable("gui.draxatomic.weave.slots"), colA(), TOP - 12, 0xFFD9B8FF);
        for (int i = 0; i < SpellWeaver.SLOTS; i++) {
            int y = TOP + i * ROW;
            List<MagicState.Spell> parts = k.woven(i);
            boolean hover = mouseX >= colA() && mouseX < colA() + 150 && mouseY >= y && mouseY < y + 11;
            if (i == slot || hover) graphics.fill(colA() - 2, y - 1, colA() + 150, y + 11, i == slot ? 0x806A2BCF : 0x40FFFFFF);
            String star = k.weave() == i ? "★ " : (i + 1) + ". ";
            Component label = parts.isEmpty() ? Component.translatable("weave.draxatomic.empty") : SpellWeaver.name(parts);
            String text = label.getString();
            int max = 150 - this.font.width(star) - 4;
            if (this.font.width(text) > max) {
                while (text.length() > 1 && this.font.width(text + "…") > max) text = text.substring(0, text.length() - 1);
                text += "…";
                if (hover) tip.add(label);
            }
            graphics.text(this.font, Component.literal(star + text), colA(), y + 1, parts.isEmpty() ? 0xFF6A6078 : 0xFFE8E0F0);
        }

        // El tejido.
        graphics.text(this.font, Component.translatable("gui.draxatomic.weave.pattern"), colB(), TOP - 12, 0xFFD9B8FF);
        MagicState.Spell formPart = SpellWeaver.formPart(draft);
        for (int i = 0; i < draft.size(); i++) {
            MagicState.Spell sp = draft.get(i);
            int y = TOP + i * ROW;
            boolean hover = mouseX >= colB() && mouseX < colB() + 160 && mouseY >= y && mouseY < y + 11;
            if (hover) graphics.fill(colB() - 2, y - 1, colB() + 160, y + 11, 0x40FF6060);
            graphics.fill(colB() - 6, y + 3, colB() - 3, y + 6, 0xFF000000 | sp.school().color());
            Component role = sp == formPart
                    ? Component.translatable("gui.draxatomic.weave.role_form")
                    : Component.translatable("weave.draxatomic.rune." + sp.id());
            graphics.text(this.font, Component.literal((i + 1) + ". ").append(Component.translatable("spell.draxatomic." + sp.id())), colB(), y + 1, 0xFFE8E0F0);
            graphics.text(this.font, role, colB() + 160 - this.font.width(role), y + 1, sp == formPart ? 0xFFFFD54A : 0xFFB07CFF);
            if (hover) tip.add(Component.translatable("gui.draxatomic.weave.remove"));
        }
        if (draft.isEmpty()) graphics.text(this.font, Component.translatable("gui.draxatomic.weave.hint"), colB(), TOP + 1, 0xFF8A8098);

        // Botones.
        for (int b = 0; b < BUTTONS.length; b++) {
            int x = buttonX(b);
            boolean hover = mouseX >= x && mouseX < x + 52 && mouseY >= buttonsY() && mouseY < buttonsY() + 14;
            boolean enabled = b == 1 || draft.size() >= 2;
            graphics.fill(x, buttonsY(), x + 52, buttonsY() + 14, enabled ? (hover ? 0xFF6A2BCF : 0xFF3A1A6A) : 0xFF2A2430);
            graphics.centeredText(this.font, Component.translatable(BUTTONS[b]), x + 26, buttonsY() + 3, enabled ? 0xFFFFFFFF : 0xFF6A6078);
        }

        // Datos del tejido.
        if (draft.size() >= 2) {
            int min = Mastery.MAX_LEVEL;
            float cost = 0;
            for (MagicState.Spell sp : draft) {
                int lvl = Mastery.level(k.masteryXp(sp));
                min = Math.min(min, lvl);
                cost += SpellWeaver.baseCost(sp) * Mastery.costFactor(lvl);
            }
            cost *= SpellWeaver.costMultiplier(draft.size());
            int cap = SpellWeaver.capacity(min);
            float chance = SpellWeaver.chance(draft.size(), min, k.stability());
            int y = buttonsY() + 22;
            graphics.text(this.font, Component.translatable("gui.draxatomic.weave.form",
                    Component.translatable("weave.draxatomic.form." + SpellWeaver.form(draft).name().toLowerCase())), colB(), y, 0xFFE8E0F0);
            graphics.text(this.font, Component.translatable("gui.draxatomic.weave.parts", draft.size(), cap, min), colB(), y + 11,
                    draft.size() > cap ? 0xFFFF6060 : 0xFFB8F5C4);
            int color = chance >= 0.9F ? 0xFFB8F5C4 : chance >= 0.5F ? 0xFFFFD54A : 0xFFFF6060;
            graphics.text(this.font, Component.translatable("gui.draxatomic.weave.chance", Math.round(chance * 100)), colB(), y + 22, color);
            graphics.text(this.font, Component.translatable("gui.draxatomic.weave.cost", Math.round(cost)), colB(), y + 33, 0xFF8AF0FF);
            if (chance < 0.5F) graphics.text(this.font, Component.translatable("gui.draxatomic.weave.danger"), colB(), y + 44, 0xFFFF6060);
        }

        // Hechizos que conoces.
        graphics.text(this.font, Component.translatable("gui.draxatomic.weave.spells"), colC(), TOP - 12, 0xFFD9B8FF);
        MagicState.Spell[] spells = MagicState.Spell.values();
        for (int i = 0; i < spells.length; i++) {
            MagicState.Spell sp = spells[i];
            int y = TOP + i * 12;
            boolean known = k.knows(sp);
            boolean used = draft.contains(sp);
            boolean hover = mouseX >= colC() && mouseX < colC() + 150 && mouseY >= y && mouseY < y + 11;
            if (hover && known && !used) graphics.fill(colC() - 2, y - 1, colC() + 150, y + 11, 0x40FFFFFF);
            graphics.fill(colC() - 6, y + 3, colC() - 3, y + 6, 0xFF000000 | sp.school().color());
            int lvl = Mastery.level(k.masteryXp(sp));
            graphics.text(this.font, Component.translatable("spell.draxatomic." + sp.id()), colC(), y + 1,
                    !known ? 0xFF4A4058 : used ? 0xFF7A7088 : 0xFFE8E0F0);
            if (known) {
                Component lv = Component.translatable("gui.draxatomic.skills.mastery_short", lvl);
                graphics.text(this.font, lv, colC() + 150 - this.font.width(lv), y + 1, 0xFFB07CFF);
            }
            if (hover && known) {
                tip.add(Component.translatable("spell.draxatomic." + sp.id()));
                tip.add(SpellWeaver.formOf(sp) != null
                        ? Component.translatable("gui.draxatomic.weave.gives_form", Component.translatable("weave.draxatomic.form." + SpellWeaver.formOf(sp).name().toLowerCase()))
                        : Component.translatable("gui.draxatomic.weave.gives_rune", Component.translatable("weave.draxatomic.rune." + sp.id())));
                tip.add(Component.translatable("weave.draxatomic.rune." + sp.id() + ".desc"));
            }
        }

        if (!tip.isEmpty()) {
            int w = 0;
            for (Component line : tip) w = Math.max(w, this.font.width(line));
            int h = tip.size() * 11;
            int x = Math.max(4, Math.min(mouseX + 10, this.width - w - 8));
            int y = Math.max(4, Math.min(mouseY + 10, this.height - h - 6));
            graphics.fill(x - 3, y - 3, x + w + 3, y + h, 0xF0080A0C);
            for (int i = 0; i < tip.size(); i++) graphics.text(this.font, tip.get(i), x, y + i * 11, i == 0 ? 0xFFE8E0F0 : 0xFFB8AEC8);
        }
    }
}
