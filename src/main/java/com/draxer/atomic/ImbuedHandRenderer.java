package com.draxer.atomic;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.neoforge.client.event.RenderHandEvent;

/** Chispas emisivas en el espacio de la mano, junto al objeto de primera persona. */
final class ImbuedHandRenderer {
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "textures/misc/projection_beam.png");

    private ImbuedHandRenderer() {}

    static void submit(RenderHandEvent event, LocalPlayer player, Element element) {
        int side = player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        float swing = event.getSwingProgress();
        float arc = Mth.sqrt(swing) * Mth.PI;
        PoseStack poses = event.getPoseStack();
        poses.pushPose();
        poses.translate(side * 0.56F, -0.52F - 0.6F * event.getEquipProgress(), -0.72F);
        poses.translate(side * -0.4F * Mth.sin(arc), 0.2F * Mth.sin(arc * 2), -0.2F * Mth.sin(swing * Mth.PI));
        poses.mulPose(Axis.YP.rotationDegrees(side * (45 - 20 * Mth.sin(swing * swing * Mth.PI))));
        poses.mulPose(Axis.ZP.rotationDegrees(side * -20 * Mth.sin(arc)));
        poses.mulPose(Axis.XP.rotationDegrees(-80 * Mth.sin(arc)));
        poses.mulPose(Axis.YP.rotationDegrees(side * -45));

        float age = player.tickCount + event.getPartialTick();
        int color = element.color();
        event.getSubmitNodeCollector().submitCustomGeometry(poses, RenderTypes.entityTranslucentEmissive(TEXTURE, false),
                (pose, buffer) -> {
                    for (int i = 0; i < 5; i++) {
                        float along = (age * 0.045F + i / 5.0F) % 1.0F;
                        float phase = age * 0.24F + i * 2.4F;
                        float x = side * (0.01F + along * 0.25F + Mth.cos(phase) * 0.035F);
                        float y = 0.08F + along * 0.40F + Mth.sin(phase) * 0.035F;
                        float z = -0.16F - along * 0.03F;
                        float radius = 0.017F + 0.007F * along;
                        spark(buffer, pose, x, y, z, radius, color, 200);
                        spark(buffer, pose, x, y, z + 0.001F, radius * 0.37F, 0xFFF8EF, 245);
                    }
                });
        poses.popPose();
    }

    private static void spark(VertexConsumer buffer, PoseStack.Pose pose, float x, float y, float z,
                              float radius, int color, int alpha) {
        vertex(buffer, pose, x - radius, y - radius, z, 0, 0, color, alpha);
        vertex(buffer, pose, x + radius, y - radius, z, 1, 0, color, alpha);
        vertex(buffer, pose, x + radius, y + radius, z, 1, 1, color, alpha);
        vertex(buffer, pose, x - radius, y + radius, z, 0, 1, color, alpha);
    }

    private static void vertex(VertexConsumer buffer, PoseStack.Pose pose, float x, float y, float z,
                               float u, float v, int color, int alpha) {
        buffer.addVertex(pose, x, y, z).setColor(alpha << 24 | color).setUv(u, v)
                .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).setLight(0xF000F0)
                .setNormal(pose, 0, 0, 1);
    }
}
