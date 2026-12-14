package com.draxer.atomic;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

/**
 * Árbol de habilidades (tecla K): las mejoras a la izquierda (clic para subir de nivel) y la
 * lista de hechizos a la derecha (clic para elegirlo).
 */
public final class SkillScreen extends Screen {
    private static final int W = 170;
    private static final int H = 19;

    public SkillScreen() {
        super(Component.translatable("gui.draxatomic.skills.title"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int left() {
        return this.width / 2 - W - 8;
    }

    private int right() {
        return this.width / 2 + 8;
    }

    private static final int TOP = 48;
    private static final Component MEDITATION = Component.translatable("gui.draxatomic.meditation.short");

    private boolean meditationHovered(double x, double y) {
        return x >= left() + W - font.width(MEDITATION) && x < left() + W && y >= TOP - 13 && y < TOP - 2;
    }

    /** Juramentos: alineado a la derecha de la columna de hechizos (la izquierda es del Control de Proyección). */
    private int vowX() {
        return right() + W - this.font.width(Component.translatable("gui.draxatomic.skills.vows"));
    }

    /** Separación entre mejoras: se aprieta si no caben en la pantalla. */
    private int step() {
        int n = MagicState.Upgrade.values().length;
        return Math.max(H + 1, Math.min(H + 3, (this.height - TOP - 20) / n));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x();
        double my = event.y();
        MagicState.Upgrade[] ups = MagicState.Upgrade.values();
        for (int i = 0; i < ups.length; i++) {
            int y = TOP + i * step();
            if (mx >= left() && mx < left() + W && my >= y && my < y + H) {
                ClientPacketDistributor.sendToServer(new MagicPayloads.Action(MagicPayloads.BUY, i));
                return true;
            }
        }
        if (meditationHovered(mx, my)) {
            minecraft.gui.setScreen(new MeditationScreen(this));
            return true;
        }
        if (mx >= left() && mx < left() + this.font.width(Component.translatable("gui.draxatomic.skills.weave")) && my >= TOP - 13 && my < TOP - 2) {
            net.minecraft.client.Minecraft.getInstance().gui.setScreen(new WeaveScreen(this));
            return true;
        }
        int vx = vowX();
        if (mx >= vx && mx < vx + this.font.width(Component.translatable("gui.draxatomic.skills.vows")) && my >= TOP - 13 && my < TOP - 2) {
            net.minecraft.client.Minecraft.getInstance().gui.setScreen(new VowScreen(this));
            return true;
        }
        if (mx >= right() && mx < right() + this.font.width(Component.translatable("gui.draxatomic.control.title"))
                && my >= TOP - 13 && my < TOP - 2) {
            net.minecraft.client.Minecraft.getInstance().gui.setScreen(new ProjectionControlScreen(this));
            return true;
        }
        MagicState.Spell[] spells = MagicState.Spell.values();
        MagicPayloads.Knowledge k = MagicPayloads.Knowledge.latest;
        for (int i = 0; i < spells.length; i++) {
            int y = TOP + i * 13;
            if (mx >= right() && mx < right() + W && my >= y && my < y + 11) {
                if (k.knows(spells[i])) ClientPacketDistributor.sendToServer(new MagicPayloads.Action(MagicPayloads.SELECT, i));
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractRenderState(graphics, mouseX, mouseY, a);
        MagicPayloads.Sync s = MagicPayloads.Sync.latest;
        graphics.fill(0, 0, this.width, this.height, 0xD0100818);
        graphics.centeredText(this.font, this.title, this.width / 2, 10, 0xFFD9B8FF);
        graphics.centeredText(this.font, Component.translatable("gui.draxatomic.skills.points", s.points(), s.xp(), Magic.XP_PER_POINT),
                this.width / 2, 22, 0xFFFFD54A);
        // Mejoras
        MagicState.Upgrade[] ups = MagicState.Upgrade.values();
        List<Component> tip = new ArrayList<>();
        for (int i = 0; i < ups.length; i++) {
            MagicState.Upgrade u = ups[i];
            int x = left();
            int y = TOP + i * step();
            int lvl = s.level(u);
            // Sin tope: pasado el nivel normal (borde dorado) se sigue subiendo, cada vez más caro.
            boolean beyond = lvl >= u.max();
            int price = u.price(lvl);
            boolean afford = s.points() >= price;
            boolean hover = mouseX >= x && mouseX < x + W && mouseY >= y && mouseY < y + H;
            int border = afford ? 0xFFB07CFF : beyond ? 0xFFC9A030 : 0xFF4A4060;
            graphics.fill(x - 1, y - 1, x + W + 1, y + H + 1, border);
            graphics.fill(x, y, x + W, y + H, hover ? 0xFF2A2038 : 0xFF1A1424);
            graphics.text(this.font, Component.translatable("upgrade.draxatomic." + u.id()), x + 4, y + 1, 0xFFE8E0F0);
            Component levelLine;
            if (!beyond) {
                StringBuilder pips = new StringBuilder();
                for (int k = 0; k < u.max(); k++) pips.append(k < lvl ? "◆" : "◇");
                levelLine = Component.literal(pips.toString());
            } else {
                levelLine = Component.translatable("gui.draxatomic.skills.level", lvl);
            }
            graphics.text(this.font, levelLine, x + 4, y + 10, beyond ? 0xFFFFD54A : 0xFFB07CFF);
            Component costLine = Component.translatable("gui.draxatomic.skills.cost", price);
            graphics.text(this.font, costLine, x + W - 4 - this.font.width(costLine), y + 10, afford ? 0xFFFFD54A : 0xFF8A8098);
            if (hover) tip.add(Component.translatable("upgrade.draxatomic." + u.id() + ".desc"));
        }
        // Hechizos: los aprendidos con su maestría; los demás, bloqueados.
        MagicPayloads.Knowledge k = MagicPayloads.Knowledge.latest;
        graphics.text(this.font, Component.translatable("gui.draxatomic.skills.spells"), right(), TOP - 12, 0xFFD9B8FF);
        MagicState.Spell[] spells = MagicState.Spell.values();
        for (int i = 0; i < spells.length; i++) {
            MagicState.Spell sp = spells[i];
            int y = TOP + i * 13;
            boolean known = k.knows(sp);
            boolean selected = s.spell() == i && known;
            boolean hover = mouseX >= right() && mouseX < right() + W && mouseY >= y && mouseY < y + 11;
            if (selected || hover) graphics.fill(right() - 2, y - 1, right() + W, y + 11, selected ? 0x806A2BCF : 0x40FFFFFF);
            graphics.fill(right() - 6, y + 3, right() - 3, y + 6, 0xFF000000 | sp.school().color());
            if (!known) {
                graphics.text(this.font, Component.literal("⊘ ").append(Component.translatable("spell.draxatomic." + sp.id())), right(), y + 1, 0xFF5A5068);
                if (hover) {
                    tip.add(Component.translatable("spell.draxatomic." + sp.id()));
                    tip.add(sp.blood() ? Component.translatable("gui.draxatomic.skills.learn_blood")
                            : Component.translatable(sp.tier() == MagicState.Tier.BASIC ? "gui.draxatomic.skills.learn_common" : "gui.draxatomic.skills.learn_rare",
                            Component.translatable("school.draxatomic." + sp.school().id())));
                }
                continue;
            }
            Component label = Component.literal(sp.toggle() ? "◈ " : "✦ ").append(Component.translatable("spell.draxatomic." + sp.id()));
            graphics.text(this.font, label, right(), y + 1, s.on(sp) ? 0xFFB8F5C4 : 0xFFE8E0F0);
            int xp = k.masteryXp(sp);
            int lvl = Mastery.level(xp);
            Component lv = Component.translatable("gui.draxatomic.skills.mastery_short", lvl);
            graphics.text(this.font, lv, right() + W - 4 - this.font.width(lv), y + 1, lvl >= Mastery.MAX_LEVEL ? 0xFFFFD54A : 0xFFB07CFF);
            // Barra de progreso al siguiente nivel.
            float progress = lvl >= Mastery.MAX_LEVEL ? 1.0F
                    : (xp - Mastery.xpFor(lvl)) / (float) (Mastery.xpFor(lvl + 1) - Mastery.xpFor(lvl));
            graphics.fill(right(), y + 10, right() + W - 4, y + 11, 0x30FFFFFF);
            graphics.fill(right(), y + 10, right() + (int) ((W - 4) * progress), y + 11, 0xC08A3BFF);
            if (hover) {
                tip.add(Component.translatable("spell.draxatomic." + sp.id() + ".desc"));
                tip.add(Component.translatable("gui.draxatomic.skills.mastery", lvl, Mastery.MAX_LEVEL,
                        xp, Mastery.xpFor(Math.min(Mastery.MAX_LEVEL, lvl + 1)),
                        Math.round((1 - Mastery.costFactor(lvl)) * 100), Math.round((Mastery.powerFactor(lvl) - 1) * 100)));
            }
        }
        // Telar: abre la pantalla para tejer hechizos.
        Component weaveLabel = Component.translatable("gui.draxatomic.skills.weave");
        boolean weaveHover = mouseX >= left() && mouseX < left() + this.font.width(weaveLabel) && mouseY >= TOP - 13 && mouseY < TOP - 2;
        graphics.text(this.font, weaveLabel, left(), TOP - 12, weaveHover ? 0xFFFFF0A0 : 0xFFFFD54A);
        if (weaveHover) tip.add(Component.translatable("gui.draxatomic.skills.weave_tip"));
        // Juramentos: al final de la columna de hechizos.
        Component vowLabel = Component.translatable("gui.draxatomic.skills.vows");
        int vx = vowX();
        boolean vowHover = mouseX >= vx && mouseX < vx + this.font.width(vowLabel) && mouseY >= TOP - 13 && mouseY < TOP - 2;
        graphics.text(this.font, vowLabel, vx, TOP - 12, vowHover ? 0xFFFFB0B0 : 0xFFE07070);
        if (vowHover) tip.add(Component.translatable("gui.draxatomic.skills.vows_tip"));
        graphics.text(font, MEDITATION, left() + W - font.width(MEDITATION), TOP - 12,
                meditationHovered(mouseX, mouseY) ? 0xFFFFF0A0 : 0xFFFFD54A);
        Component controlLabel = Component.translatable("gui.draxatomic.control.title");
        boolean controlHover = mouseX >= right() && mouseX < right() + font.width(controlLabel)
                && mouseY >= TOP - 13 && mouseY < TOP - 2;
        graphics.text(font, controlLabel, right(), TOP - 12, controlHover ? 0xFFFFF0A0 : 0xFFFFD54A);
        graphics.centeredText(this.font, Component.translatable("gui.draxatomic.skills.keys"), this.width / 2, this.height - 14, 0xFF8A8098);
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
