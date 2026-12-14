package com.draxer.atomic;

import com.google.common.reflect.TypeToken;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.renderstate.RegisterRenderStateModifiersEvent;

/** Las gotas se dibujan con el objetivo, así que desaparecen junto con la marca. */
@EventBusSubscriber(modid = DraxAtomic.MOD_ID, value = Dist.CLIENT)
final class WetDropletRenderer {
    private static final ContextKey<Boolean> WET =
            new ContextKey<>(Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "wet_droplets"));
    private static final RenderType DROPLETS = RenderTypes.entityTranslucentEmissive(
            Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "textures/misc/projection_beam.png"), false);

    private WetDropletRenderer() {}

    @SubscribeEvent
    static void register(RegisterRenderStateModifiersEvent event) {
        event.registerEntityModifier(new TypeToken<LivingEntityRenderer<? extends LivingEntity, ? extends LivingEntityRenderState, ?>>() {},
                (LivingEntity entity, LivingEntityRenderState state) -> {
                    Long until = entity.getExistingDataOrNull(Mana.WET_UNTIL.value());
                    state.setRenderData(WET, until != null && entity.isAlive() && until > entity.level().getGameTime());
                });
    }

    @SubscribeEvent
    static void render(RenderLivingEvent.Post<?, ?, ?> event) {
        LivingEntityRenderState state = event.getRenderState();
        if (state.isInvisible || !state.getRenderDataOrDefault(WET, false)) return;
        float height = state.boundingBoxHeight;
        float radius = state.boundingBoxWidth * 0.56F + 0.09F;
        float age = state.ageInTicks;
        event.getSubmitNodeCollector().submitCustomGeometry(event.getPoseStack(), DROPLETS, (pose, buffer) -> {
            for (int i = 0; i < 4; i++) {
                float travel = (age * 0.065F + i * 0.25F) % 1.0F;
                double angle = i * Math.PI / 2.0 + age * 0.04;
                float x = radius * (float) Math.cos(angle);
                float z = radius * (float) Math.sin(angle);
                float y = height * (0.82F - 0.65F * travel);
                int alpha = (int) (165 * Math.min(1.0F, 5.0F * Math.min(travel, 1.0F - travel)));
                if (alpha == 0) continue;
                drop(buffer, pose, x, y, z, 0.027F, 0, alpha);
                drop(buffer, pose, x, y, z, 0, 0.027F, alpha);
            }
        });
    }

    private static void drop(VertexConsumer buffer, PoseStack.Pose pose, float x, float y, float z,
                             float dx, float dz, int alpha) {
        vertex(buffer, pose, x, y + 0.075F, z, 0.50F, 0.45F, 0x9DE1FF, alpha);
        vertex(buffer, pose, x + dx, y - 0.012F, z + dz, 0.58F, 0.50F, 0x50B7FF, alpha);
        vertex(buffer, pose, x, y - 0.058F, z, 0.50F, 0.55F, 0x2072D5, alpha);
        vertex(buffer, pose, x - dx, y - 0.012F, z - dz, 0.42F, 0.50F, 0x50B7FF, alpha);
    }

    private static void vertex(VertexConsumer buffer, PoseStack.Pose pose, float x, float y, float z,
                               float u, float v, int rgb, int alpha) {
        buffer.addVertex(pose, x, y, z).setColor(alpha << 24 | rgb).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, 1);
    }
}
