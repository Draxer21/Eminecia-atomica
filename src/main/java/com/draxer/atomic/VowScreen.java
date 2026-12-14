package com.draxer.atomic;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

/**
 * Juramentos (desde la pantalla K): restricciones que uno se impone a cambio de poder. Clic para
 * jurar (hasta 2); Shift + clic sobre uno jurado para romperlo, lo que sella la magia un día.
 */
public final class VowScreen extends Screen {
    private static final int W = 300;
    private static final int H = 30;
    private static final int TOP = 52;
    private final Screen parent;

    public VowScreen(Screen parent) {
        super(Component.translatable("gui.draxatomic.vows.title"));
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        net.minecraft.client.Minecraft.getInstance().gui.setScreen(parent);
    }

    private int left() {
        return this.width / 2 - W / 2;
    }

    private int rowY(int i) {
        return TOP + i * (H + 4);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x();
        double my = event.y();
        MageBody.Vow[] vows = MageBody.Vow.values();
        int taken = MagicPayloads.Sync.latest.vows();
        for (int i = 0; i < vows.length; i++) {
            int y = rowY(i);
            if (mx >= left() && mx < left() + W && my >= y && my < y + H) {
                boolean has = (taken & vows[i].bit()) != 0;
                // Romper exige Shift, para que no sea un accidente.
                if (has && !event.hasShiftDown()) return true;
                ClientPacketDistributor.sendToServer(new MagicPayloads.Action(MagicPayloads.VOW, i));
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractRenderState(graphics, mouseX, mouseY, a);
        MagicPayloads.Sync s = MagicPayloads.Sync.latest;
        graphics.fill(0, 0, this.width, this.height, 0xD0140810);
        graphics.centeredText(this.font, this.title, this.width / 2, 10, 0xFFFF9090);
        Component sub = s.sealed() ? Component.translatable("gui.draxatomic.vows.sealed")
                : Component.translatable("gui.draxatomic.vows.count", Integer.bitCount(s.vows()), MageBody.MAX_VOWS);
        graphics.centeredText(this.font, sub, this.width / 2, 24, s.sealed() ? 0xFFFF5050 : 0xFFD0B0B0);
        graphics.centeredText(this.font, Component.translatable("gui.draxatomic.vows.hint"), this.width / 2, 36, 0xFF8A7878);
        List<Component> tip = new ArrayList<>();
        MageBody.Vow[] vows = MageBody.Vow.values();
        for (int i = 0; i < vows.length; i++) {
            MageBody.Vow v = vows[i];
            int x = left();
            int y = rowY(i);
            boolean has = (s.vows() & v.bit()) != 0;
            boolean hover = mouseX >= x && mouseX < x + W && mouseY >= y && mouseY < y + H;
            int border = has ? 0xFFE0B040 : 0xFF5A3A40;
            graphics.fill(x - 1, y - 1, x + W + 1, y + H + 1, border);
            graphics.fill(x, y, x + W, y + H, hover ? 0xFF2C1820 : 0xFF1C1014);
            graphics.text(this.font, Component.literal(has ? "⚖ " : "· ").append(Component.translatable("vow.draxatomic." + v.id())),
                    x + 5, y + 4, has ? 0xFFFFD54A : 0xFFF0E0E0);
            graphics.text(this.font, Component.translatable("vow.draxatomic." + v.id() + ".bonus"), x + 5, y + 17, 0xFFB0D890);
            if (hover) {
                tip.add(Component.translatable("vow.draxatomic." + v.id() + ".desc"));
                tip.add(Component.translatable(has ? "gui.draxatomic.vows.break_tip" : "gui.draxatomic.vows.take_tip"));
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
