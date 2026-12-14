package com.draxer.atomic;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import org.lwjgl.glfw.GLFW;

/** Teclas de magia (R lanzar, Z cambiar hechizo, V comprimir, K habilidades, X artes elementales, C imbuir/despertar) y su parte del HUD. */
@EventBusSubscriber(modid = DraxAtomic.MOD_ID, value = Dist.CLIENT)
public final class MagicClient {
    private MagicClient() {}

    public static final KeyMapping.Category CATEGORY =
            new KeyMapping.Category(Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "magic"));
    public static final KeyMapping CAST = new KeyMapping("key.draxatomic.cast", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, CATEGORY);
    public static final KeyMapping NEXT = new KeyMapping("key.draxatomic.next_spell", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z, CATEGORY);
    public static final KeyMapping COMPRESS = new KeyMapping("key.draxatomic.compress", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, CATEGORY);
    public static final KeyMapping SKILLS = new KeyMapping("key.draxatomic.skills", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, CATEGORY);
    /** X: arte elemental (Shift + X: cambiar de elemento). */
    public static final KeyMapping ART = new KeyMapping("key.draxatomic.art", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_X, CATEGORY);
    /** C: imbuir el arma (Shift + C: despertar elemental). */
    public static final KeyMapping IMBUE = new KeyMapping("key.draxatomic.imbue", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_C, CATEGORY);

    private static boolean compressing;

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.registerCategory(CATEGORY);
        event.register(CAST);
        event.register(NEXT);
        event.register(COMPRESS);
        event.register(SKILLS);
        event.register(ART);
        event.register(IMBUE);
    }

    @SubscribeEvent
    public static void registerPayloads(RegisterClientPayloadHandlersEvent event) {
        event.register(MagicPayloads.Sync.TYPE, (payload, context) -> MagicPayloads.Sync.latest = payload);
        event.register(MagicPayloads.Knowledge.TYPE, (payload, context) -> MagicPayloads.Knowledge.latest = payload);
        event.register(MagicPayloads.Elements.TYPE, (payload, context) -> MagicPayloads.Elements.latest = payload);
    }

    @SubscribeEvent
    public static void registerProjectionRenderer(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ShadowGarden.PROJECTION_BEAM.value(), ProjectionBeamRenderer::new);
    }

    @SubscribeEvent
    public static void registerHud(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.HOTBAR,
                Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "magic_hud"), MagicClient::renderHud);
    }

    private static boolean castHeld;
    /** Shift + R mantenido: cantando el hechizo. */
    private static boolean chanting;

    private static void send(int action, int arg) {
        ClientPacketDistributor.sendToServer(new MagicPayloads.Action(action, arg));
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;
        while (CAST.consumeClick()) {
            if (player.isShiftKeyDown() && !chanting) {
                chanting = true;
                send(MagicPayloads.HOLD_START, 1);
            } else if (!chanting) {
                send(MagicPayloads.CAST, 0);
            }
        }
        if (chanting && !CAST.isDown()) {
            chanting = false;
            send(MagicPayloads.HOLD_STOP, 1);
        }
        while (NEXT.consumeClick()) send(player.isShiftKeyDown() ? MagicPayloads.PREV : MagicPayloads.NEXT, 0);
        while (SKILLS.consumeClick()) mc.gui.setScreen(new SkillScreen());
        while (ART.consumeClick()) send(player.isShiftKeyDown() ? ElementalArts.ACTION_NEXT : ElementalArts.ACTION_ART, 0);
        while (IMBUE.consumeClick()) send(player.isShiftKeyDown() ? ElementalArts.ACTION_AWAKEN : ElementalArts.ACTION_IMBUE, 0);
        boolean holding = CAST.isDown() && !chanting;
        if (holding != castHeld) {
            castHeld = holding;
            send(holding ? MagicPayloads.HOLD_START : MagicPayloads.HOLD_STOP, 0);
        }
        boolean down = COMPRESS.isDown();
        if (down != compressing) {
            compressing = down;
            send(down ? MagicPayloads.COMPRESS_START : MagicPayloads.COMPRESS_STOP, 0);
        }
    }

    /** Hechizo elegido, nivel de compresión y hechizos sostenidos, bajo la barra de poder. */
    private static void renderHud(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || player.isSpectator()) return;
        MagicPayloads.Sync s = MagicPayloads.Sync.latest;
        int cx = graphics.guiWidth() / 2;
        int y = graphics.guiHeight() - 12;
        MagicState.Spell spell = MagicState.Spell.of(s.spell());
        Component name = Component.translatable("spell.draxatomic." + spell.id());
        // Solo se muestra si el jugador ya usa la magia (tiene la espada, poder gastado o algo activo).
        boolean show = player.getMainHandItem().getItem() instanceof SlimeSwordItem || s.compression() > 0 || s.toggles() != 0 || s.xp() > 0 || s.points() > 0;
        if (!show) return;
        int x = cx + 91 + 8;
        MagicPayloads.Knowledge knowledge = MagicPayloads.Knowledge.latest;
        int w = knowledge.weave();
        if (w >= 0 && knowledge.woven(w).size() + knowledge.wovenElements(w).size() >= 2) {
            // Hechizo tejido elegido.
            graphics.text(mc.font, Component.literal("✧ ").append(SpellWeaver.name(knowledge.woven(w), knowledge.wovenElements(w))), x, y - 10, 0xFFFFD54A);
        } else {
            int mastery = Mastery.level(knowledge.masteryXp(spell));
            Component spellLabel = Component.literal("✦ ").append(name);
            if (mastery > 0) spellLabel = spellLabel.copy().append(Component.literal(" ✧" + mastery).withColor(mastery >= Mastery.MAX_LEVEL ? 0xFFD54A : 0xB07CFF));
            graphics.text(mc.font, spellLabel, x, y - 10, s.on(spell) ? 0xFFB8F5C4 : 0xFFD9B8FF);
        }
        // Compresión: rombos llenos por nivel.
        int max = 3 + s.level(MagicState.Upgrade.COMPRESSION) + s.tolerance();
        // Por encima del límite (sobrecompresión) los rombos salen en rojo.
        int shown = Math.max(max, s.compression());
        for (int i = 0; i < shown; i++) {
            int px = x + i * 7;
            int color = i >= max ? 0xFFFF3B6B : i < s.compression() ? 0xFF8A3BFF : 0x60FFFFFF;
            graphics.fill(px + 2, y, px + 4, y + 6, color);
            graphics.fill(px + 1, y + 1, px + 5, y + 5, color);
        }
        // Canto: versos completados.
        if (s.verses() >= 0) {
            StringBuilder marks = new StringBuilder("♪ ");
            for (int i = 0; i < MageBody.MAX_VERSES; i++) marks.append(i < s.verses() ? "◆" : "◇");
            graphics.text(mc.font, Component.translatable("gui.draxatomic.chant").append(" " + marks), x, y - 20, 0xFFE0C8FF);
        }
        // Fatiga: barra fina bajo los rombos (amarilla, luego roja; parpadea si está por desbordarse).
        if (s.fatigue() > 0) {
            int bw = 40;
            int fw = bw * Math.min(100, s.fatigue()) / 100;
            int color = s.fatigue() >= 100 ? ((player.tickCount / 4) % 2 == 0 ? 0xFFFF3030 : 0xFFFFFFFF)
                    : s.fatigue() >= 60 ? 0xFFFF7A30 : 0xFFE0C040;
            graphics.fill(x, y + 8, x + bw, y + 10, 0x60000000);
            graphics.fill(x, y + 8, x + fw, y + 10, color);
        }
        // Sostenidos activos.
        int tx = cx - 91 - 8;
        int line = 0;
        for (MagicState.Spell t : MagicState.Spell.values()) {
            if (!t.toggle() || !s.on(t)) continue;
            Component label = Component.translatable("spell.draxatomic." + t.id());
            graphics.text(mc.font, label, tx - mc.font.width(label), y - 22 - line * 10, 0xFFB8F5C4);
            line++;
        }
        if (s.points() > 0) {
            Component p = Component.translatable("gui.draxatomic.points_hint", s.points());
            graphics.text(mc.font, p, x + 7 * max + 4, y - 1, 0xFFFFD54A);
        }
    }
}
