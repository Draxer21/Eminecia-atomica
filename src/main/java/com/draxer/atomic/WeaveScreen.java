package com.draxer.atomic;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

/**
 * Telar de hechizos (desde la pantalla K): eliges un espacio, sumas hechizos y elementos (clic en la
 * lista de la derecha; arriba se cambia entre Hechizos y Elementos), quitas piezas (clic en el tejido)
 * y guardas. Muestra la forma, las reacciones, cuántas piezas aguantas, la probabilidad de éxito y el costo.
 */
public final class WeaveScreen extends Screen {
    private static final int TOP = 56;
    private static final int ROW = 13;
    private final Screen parent;
    private int slot;
    private boolean elementsTab;
    private final List<MagicState.Spell> draft = new ArrayList<>();
    private final List<Element> draftElements = new ArrayList<>();

    public WeaveScreen(Screen parent) {
        super(Component.translatable("gui.draxatomic.weave.title"));
        this.parent = parent;
        MagicPayloads.Knowledge k = MagicPayloads.Knowledge.latest;
        this.slot = Math.max(0, k.weave());
        load();
    }

    private void load() {
        draft.clear();
        draftElements.clear();
        draft.addAll(MagicPayloads.Knowledge.latest.woven(slot));
        draftElements.addAll(MagicPayloads.Knowledge.latest.wovenElements(slot));
    }

    private int pieces() {
        return draft.size() + draftElements.size();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        net.minecraft.client.Minecraft.getInstance().gui.setScreen(parent);
    }

    /** Ancho de cada columna: se ajusta a la pantalla. */
    private int unit() {
        return Math.max(100, Math.min(160, (this.width - 40) / 3));
    }

    private int colA() {
        return this.width / 2 - unit() * 3 / 2 - 10;
    }

    private int colB() {
        return this.width / 2 - unit() / 2;
    }

    private int colC() {
        return this.width / 2 + unit() / 2 + 10;
    }

    /** Alto de las filas de la lista: se aprieta si no caben. */
    private int listRow() {
        int n = elementsTab ? Element.values().length : MagicState.Spell.values().length;
        return Math.max(9, Math.min(12, (this.height - TOP - 6) / n));
    }

    private int buttonsY() {
        return TOP + SpellWeaver.MAX_PARTS * ROW + 8;
    }

    private int buttonW() {
        return unit() / 3 - 2;
    }

    /** Recorta un texto con "…" si no cabe. */
    private String fit(String text, int width) {
        if (this.font.width(text) <= width) return text;
        while (text.length() > 1 && this.font.width(text + "…") > width) text = text.substring(0, text.length() - 1);
        return text + "…";
    }

    private static final String[] BUTTONS = {"gui.draxatomic.weave.save", "gui.draxatomic.weave.clear", "gui.draxatomic.weave.use"};

    private int buttonX(int i) {
        return colB() + i * (buttonW() + 3);
    }

    private int tabX(boolean elements) {
        return elements ? colC() + unit() / 2 + 2 : colC();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x();
        double my = event.y();
        // Pestañas.
        if (my >= TOP - 14 && my < TOP - 2) {
            if (mx >= tabX(false) && mx < tabX(false) + unit() / 2 - 2) {
                elementsTab = false;
                return true;
            }
            if (mx >= tabX(true) && mx < tabX(true) + unit() / 2 - 2) {
                elementsTab = true;
                return true;
            }
        }
        // Espacios.
        for (int i = 0; i < SpellWeaver.SLOTS; i++) {
            int y = TOP + i * ROW;
            if (mx >= colA() && mx < colA() + unit() && my >= y && my < y + 11) {
                slot = i;
                load();
                return true;
            }
        }
        // Piezas del tejido (clic = quitar).
        for (int i = 0; i < pieces(); i++) {
            int y = TOP + i * ROW;
            if (mx >= colB() && mx < colB() + unit() && my >= y && my < y + 11) {
                if (i < draft.size()) draft.remove(i);
                else draftElements.remove(i - draft.size());
                return true;
            }
        }
        // Lista de la derecha (clic = sumar).
        int n = elementsTab ? Element.values().length : MagicState.Spell.values().length;
        for (int i = 0; i < n; i++) {
            int y = TOP + i * listRow();
            if (mx >= colC() && mx < colC() + unit() && my >= y && my < y + 11) {
                if (pieces() >= SpellWeaver.MAX_PARTS) return true;
                if (elementsTab) {
                    Element e = Element.values()[i];
                    if (MagicPayloads.Elements.latest.knows(e) && !draftElements.contains(e)) draftElements.add(e);
                } else {
                    MagicState.Spell sp = MagicState.Spell.values()[i];
                    if (MagicPayloads.Knowledge.latest.knows(sp) && !draft.contains(sp)) draft.add(sp);
                }
                return true;
            }
        }
        // Botones.
        for (int b = 0; b < BUTTONS.length; b++) {
            if (mx >= buttonX(b) && mx < buttonX(b) + buttonW() && my >= buttonsY() && my < buttonsY() + 14) {
                switch (b) {
                    case 0 -> {
                        if (pieces() >= 2) send();
                    }
                    case 1 -> {
                        draft.clear();
                        draftElements.clear();
                        send();
                    }
                    case 2 -> {
                        if (pieces() >= 2) {
                            send();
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

    private void send() {
        List<Integer> parts = new ArrayList<>(draft.stream().map(Enum::ordinal).toList());
        for (Element e : draftElements) parts.add(SpellWeaver.ELEMENT_OFFSET + e.ordinal());
        ClientPacketDistributor.sendToServer(new MagicPayloads.Weave(slot, parts));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractRenderState(graphics, mouseX, mouseY, a);
        graphics.fill(0, 0, this.width, this.height, 0xC0100818);
        MagicPayloads.Knowledge k = MagicPayloads.Knowledge.latest;
        MagicPayloads.Elements els = MagicPayloads.Elements.latest;
        List<Component> tip = new ArrayList<>();

        graphics.centeredText(this.font, this.title, this.width / 2, 8, 0xFFE8D0FF);
        Element affinity = els.affinity() >= 0 && els.affinity() < Element.values().length ? Element.values()[els.affinity()] : null;
        if (affinity != null) {
            graphics.centeredText(this.font, Component.translatable("gui.draxatomic.weave.affinity",
                    Component.translatable("element.draxatomic." + affinity.id()).withColor(affinity.color())), this.width / 2, 18, 0xFFB8AEC8);
        }
        Component name = pieces() == 0 ? Component.translatable("gui.draxatomic.weave.pick") : SpellWeaver.name(draft, draftElements);
        graphics.centeredText(this.font, Component.literal(fit(name.getString(), this.width - 20)), this.width / 2, 30, 0xFFFFD54A);

        // Espacios guardados.
        graphics.text(this.font, Component.translatable("gui.draxatomic.weave.slots"), colA(), TOP - 12, 0xFFD9B8FF);
        for (int i = 0; i < SpellWeaver.SLOTS; i++) {
            int y = TOP + i * ROW;
            List<MagicState.Spell> parts = k.woven(i);
            List<Element> partEls = k.wovenElements(i);
            boolean empty = parts.isEmpty() && partEls.isEmpty();
            boolean hover = mouseX >= colA() && mouseX < colA() + unit() && mouseY >= y && mouseY < y + 11;
            if (i == slot || hover) graphics.fill(colA() - 2, y - 1, colA() + unit(), y + 11, i == slot ? 0x806A2BCF : 0x40FFFFFF);
            String star = k.weave() == i ? "★ " : (i + 1) + ". ";
            Component label = empty ? Component.translatable("weave.draxatomic.empty") : SpellWeaver.name(parts, partEls);
            String text = label.getString();
            int max = unit() - this.font.width(star) - 4;
            if (this.font.width(text) > max) {
                text = fit(text, max);
                if (hover) tip.add(label);
            }
            graphics.text(this.font, Component.literal(star + text), colA(), y + 1, empty ? 0xFF6A6078 : 0xFFE8E0F0);
        }

        // El tejido: hechizos y luego elementos.
        graphics.text(this.font, Component.translatable("gui.draxatomic.weave.pattern"), colB(), TOP - 12, 0xFFD9B8FF);
        MagicState.Spell formPart = SpellWeaver.formPart(draft);
        for (int i = 0; i < pieces(); i++) {
            int y = TOP + i * ROW;
            boolean hover = mouseX >= colB() && mouseX < colB() + unit() && mouseY >= y && mouseY < y + 11;
            if (hover) graphics.fill(colB() - 2, y - 1, colB() + unit(), y + 11, 0x40FF6060);
            Component role;
            String label;
            int dot;
            if (i < draft.size()) {
                MagicState.Spell sp = draft.get(i);
                role = sp == formPart ? Component.translatable("gui.draxatomic.weave.role_form") : Component.translatable("weave.draxatomic.rune." + sp.id());
                label = Component.translatable("spell.draxatomic." + sp.id()).getString();
                dot = sp.school().color();
            } else {
                Element e = draftElements.get(i - draft.size());
                role = Component.translatable("gui.draxatomic.weave.role_element");
                label = Component.translatable("element.draxatomic." + e.id()).getString();
                dot = e.color();
            }
            graphics.fill(colB() - 6, y + 3, colB() - 3, y + 6, 0xFF000000 | dot);
            graphics.text(this.font, Component.literal(fit((i + 1) + ". " + label, unit() - this.font.width(role) - 6)), colB(), y + 1, 0xFFE8E0F0);
            graphics.text(this.font, role, colB() + unit() - this.font.width(role), y + 1, i < draft.size() && draft.get(i) == formPart ? 0xFFFFD54A : 0xFFB07CFF);
            if (hover) tip.add(Component.translatable("gui.draxatomic.weave.remove"));
        }
        if (pieces() == 0) graphics.text(this.font, Component.translatable("gui.draxatomic.weave.hint"), colB(), TOP + 1, 0xFF8A8098);

        // Botones.
        for (int b = 0; b < BUTTONS.length; b++) {
            int x = buttonX(b);
            boolean hover = mouseX >= x && mouseX < x + buttonW() && mouseY >= buttonsY() && mouseY < buttonsY() + 14;
            boolean enabled = b == 1 || pieces() >= 2;
            graphics.fill(x, buttonsY(), x + buttonW(), buttonsY() + 14, enabled ? (hover ? 0xFF6A2BCF : 0xFF3A1A6A) : 0xFF2A2430);
            graphics.centeredText(this.font, Component.translatable(BUTTONS[b]), x + buttonW() / 2, buttonsY() + 3, enabled ? 0xFFFFFFFF : 0xFF6A6078);
        }

        // Reacciones (bajo los botones).
        List<ElementalMagic.Reaction> reactions = ElementalMagic.reactions(draftElements);
        for (int i = 0; i < reactions.size(); i++) {
            ElementalMagic.Reaction r = reactions.get(i);
            int y = buttonsY() + 20 + i * 11;
            Component line = Component.literal("⚡ ").append(Component.translatable("reaction.draxatomic." + r.id()));
            graphics.text(this.font, Component.literal(fit(line.getString(), unit())), colB(), y, 0xFFFFB040);
            if (mouseX >= colB() && mouseX < colB() + unit() && mouseY >= y && mouseY < y + 10) {
                tip.add(Component.translatable("reaction.draxatomic." + r.id()));
                tip.add(Component.translatable("reaction.draxatomic." + r.id() + ".desc"));
            }
        }

        // Datos del tejido.
        if (ManaTorrent.matches(draft, draftElements)) {
            int y = TOP + SpellWeaver.SLOTS * ROW + 10;
            int ix = colA();
            ManaPayload mana = ManaPayload.latest;
            int minimum = ManaTorrent.minimum(mana.max());
            graphics.text(this.font, Component.translatable("weave.draxatomic.torrent"), ix, y, 0xFFE8E0F0);
            graphics.text(this.font, Component.literal(fit(Component.translatable("gui.draxatomic.weave.torrent_cost", mana.mana())
                    .getString(), unit())), ix, y + 11, 0xFF8AF0FF);
            graphics.text(this.font, Component.translatable("gui.draxatomic.weave.torrent_minimum", minimum), ix, y + 22,
                    mana.mana() >= minimum ? 0xFFB8F5C4 : 0xFFFF6060);
            graphics.text(this.font, Component.literal(fit(Component.translatable("gui.draxatomic.weave.torrent_aim")
                    .getString(), unit())), ix, y + 33, 0xFFB8F5C4);
        } else if (pieces() >= 2) {
            boolean creative = minecraft.player != null && minecraft.player.isCreative();
            int min = Mastery.MAX_LEVEL;
            if (!creative) {
                for (MagicState.Spell sp : draft) min = Math.min(min, Mastery.level(k.masteryXp(sp)));
                for (Element e : draftElements) min = Math.min(min, Mastery.level(els.masteryXp(e)));
            }
            MagicPayloads.Sync sync = MagicPayloads.Sync.latest;
            int cost = creative ? 0 : SpellWeaver.cost(draft, draftElements, sync.level(MagicState.Upgrade.EFFICIENCY),
                    sync.on(MagicState.Spell.AWAKENING), sp -> Mastery.level(k.masteryXp(sp)), e -> Mastery.level(els.masteryXp(e)));
            int cap = SpellWeaver.capacity(min);
            float chance = SpellWeaver.chance(pieces(), min, k.stability());
            int y = TOP + SpellWeaver.SLOTS * ROW + 10;
            int ix = colA();
            graphics.text(this.font, Component.translatable("gui.draxatomic.weave.form",
                    Component.translatable("weave.draxatomic.form." + SpellWeaver.form(draft).name().toLowerCase())), ix, y, 0xFFE8E0F0);
            graphics.text(this.font, Component.literal(fit(Component.translatable("gui.draxatomic.weave.parts", pieces(), cap, min).getString(), unit())),
                    ix, y + 11, pieces() > cap ? 0xFFFF6060 : 0xFFB8F5C4);
            int color = chance >= 0.9F ? 0xFFB8F5C4 : chance >= 0.5F ? 0xFFFFD54A : 0xFFFF6060;
            graphics.text(this.font, Component.translatable("gui.draxatomic.weave.chance", Math.round(chance * 100)), ix, y + 22, color);
            graphics.text(this.font, Component.translatable("gui.draxatomic.weave.cost", cost), ix, y + 33, 0xFF8AF0FF);
            if (chance < 0.5F) {
                graphics.text(this.font, Component.literal(fit(Component.translatable("gui.draxatomic.weave.danger").getString(), unit())), ix, y + 44, 0xFFFF6060);
            }
        }

        // Pestañas: Hechizos | Elementos.
        for (boolean tab : new boolean[] {false, true}) {
            int x = tabX(tab);
            boolean on = elementsTab == tab;
            graphics.fill(x, TOP - 14, x + unit() / 2 - 2, TOP - 2, on ? 0xFF6A2BCF : 0xFF2A1A40);
            graphics.centeredText(this.font, Component.translatable(tab ? "gui.draxatomic.weave.tab_elements" : "gui.draxatomic.weave.tab_spells"),
                    x + unit() / 4 - 1, TOP - 12, on ? 0xFFFFFFFF : 0xFF9A90A8);
        }
        if (elementsTab) elementList(graphics, mouseX, mouseY, els, affinity, tip);
        else spellList(graphics, mouseX, mouseY, k, tip);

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

    private void spellList(GuiGraphicsExtractor graphics, int mouseX, int mouseY, MagicPayloads.Knowledge k, List<Component> tip) {
        MagicState.Spell[] spells = MagicState.Spell.values();
        for (int i = 0; i < spells.length; i++) {
            MagicState.Spell sp = spells[i];
            int y = TOP + i * listRow();
            boolean known = k.knows(sp);
            boolean used = draft.contains(sp);
            boolean hover = mouseX >= colC() && mouseX < colC() + unit() && mouseY >= y && mouseY < y + 11;
            if (hover && known && !used) graphics.fill(colC() - 2, y - 1, colC() + unit(), y + 11, 0x40FFFFFF);
            graphics.fill(colC() - 6, y + 3, colC() - 3, y + 6, 0xFF000000 | sp.school().color());
            int lvl = Mastery.level(k.masteryXp(sp));
            graphics.text(this.font, Component.literal(fit(Component.translatable("spell.draxatomic." + sp.id()).getString(), unit() - 26)), colC(), y + 1,
                    !known ? 0xFF4A4058 : used ? 0xFF7A7088 : 0xFFE8E0F0);
            if (known) {
                Component lv = Component.translatable("gui.draxatomic.skills.mastery_short", lvl);
                graphics.text(this.font, lv, colC() + unit() - this.font.width(lv), y + 1, 0xFFB07CFF);
            }
            if (hover && known) {
                tip.add(Component.translatable("spell.draxatomic." + sp.id()));
                tip.add(SpellWeaver.formOf(sp) != null
                        ? Component.translatable("gui.draxatomic.weave.gives_form", Component.translatable("weave.draxatomic.form." + SpellWeaver.formOf(sp).name().toLowerCase()))
                        : Component.translatable("gui.draxatomic.weave.gives_rune", Component.translatable("weave.draxatomic.rune." + sp.id())));
                tip.add(Component.translatable("weave.draxatomic.rune." + sp.id() + ".desc"));
            }
        }
    }

    private void elementList(GuiGraphicsExtractor graphics, int mouseX, int mouseY, MagicPayloads.Elements els, Element affinity, List<Component> tip) {
        Element[] all = Element.values();
        for (int i = 0; i < all.length; i++) {
            Element e = all[i];
            int y = TOP + i * listRow();
            boolean known = els.knows(e);
            boolean used = draftElements.contains(e);
            boolean hover = mouseX >= colC() && mouseX < colC() + unit() && mouseY >= y && mouseY < y + 11;
            if (hover && known && !used) graphics.fill(colC() - 2, y - 1, colC() + unit(), y + 11, 0x40FFFFFF);
            graphics.fill(colC() - 6, y + 3, colC() - 3, y + 6, 0xFF000000 | e.color());
            MutableComponent label = Component.literal(e == affinity ? "★ " : known ? "" : "⊘ ")
                    .append(Component.translatable("element.draxatomic." + e.id()));
            graphics.text(this.font, label, colC(), y + 1, !known ? 0xFF4A4058 : used ? 0xFF7A7088 : 0xFF000000 | e.color());
            if (known) {
                Component lv = Component.translatable("gui.draxatomic.skills.mastery_short", Mastery.level(els.masteryXp(e)));
                graphics.text(this.font, lv, colC() + unit() - this.font.width(lv), y + 1, 0xFFB07CFF);
            }
            if (hover) {
                tip.add(Component.translatable("element.draxatomic." + e.id()).withColor(e.color()));
                tip.add(Component.translatable("element.draxatomic." + e.id() + ".desc"));
                if (e == affinity) tip.add(Component.translatable("gui.draxatomic.weave.affinity_tip"));
                if (!known && e.fused()) {
                    tip.add(Component.translatable("gui.draxatomic.weave.learn_fusion",
                            Component.translatable("element.draxatomic." + e.fusionA().id()),
                            Component.translatable("element.draxatomic." + e.fusionB().id()), Element.FUSION_LEVEL));
                } else if (!known) {
                    tip.add(Component.translatable("gui.draxatomic.weave.learn_element"));
                }
                if (known && e.fused()) {
                    tip.add(Component.translatable("gui.draxatomic.weave.fusion_of",
                            Component.translatable("element.draxatomic." + e.fusionA().id()),
                            Component.translatable("element.draxatomic." + e.fusionB().id())));
                }
            }
        }
    }
}
