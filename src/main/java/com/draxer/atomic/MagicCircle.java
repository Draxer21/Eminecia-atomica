package com.draxer.atomic;

import java.util.List;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Círculos mágicos: cada hechizo dibuja su círculo de luz delante de quien lo lanza, del color de su
 * elemento o escuela. Un tejido muestra un anillo por cada pieza y una estrella con tantas puntas como
 * piezas tenga, así se ve de lejos qué tan complejo es lo que viene.
 */
public final class MagicCircle {
    private MagicCircle() {}

    /** Círculo de un hechizo simple o un arte elemental. */
    static void cast(ServerLevel level, ServerPlayer player, int color) {
        draw(level, player, List.of(color), 5, 1.1);
    }

    /** Círculo de un tejido: un anillo por pieza (máximo 4 anillos), con los colores de sus piezas. */
    static void weave(ServerLevel level, ServerPlayer player, List<Integer> colors, int pieces) {
        draw(level, player, colors, Math.max(5, Math.min(8, pieces + 3)), 1.2 + 0.15 * pieces);
    }

    private static void draw(ServerLevel level, ServerPlayer player, List<Integer> colors, int points, double radius) {
        if (colors.isEmpty() || !AtomicConfig.magicCircles()) return;
        Vec3 normal = player.getLookAngle().normalize();
        Vec3 center = player.getEyePosition().add(normal.scale(1.4)).subtract(0, 0.2, 0);
        // Base del plano del círculo (perpendicular a la mirada).
        Vec3 up = Math.abs(normal.y) > 0.95 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 u = normal.cross(up).normalize();
        Vec3 v = u.cross(normal).normalize();
        double spin = (player.tickCount % 360) * 0.05;

        int rings = Math.min(4, colors.size());
        for (int r = 0; r < Math.max(1, rings); r++) {
            DustParticleOptions dust = new DustParticleOptions(colors.get(r % colors.size()), r == 0 ? 0.9F : 0.7F);
            double rad = radius * (1.0 - 0.18 * r);
            int n = (int) Math.round(22 * rad);
            for (int i = 0; i < n; i++) {
                double a = spin * (r % 2 == 0 ? 1 : -1) + i * Math.PI * 2 / n;
                Vec3 p = center.add(u.scale(Math.cos(a) * rad)).add(v.scale(Math.sin(a) * rad));
                level.sendParticles(dust, p.x, p.y, p.z, 1, 0, 0, 0, 0);
            }
        }
        // Estrella interior: une cada punta con la que está a dos lugares.
        DustParticleOptions star = new DustParticleOptions(colors.get(0), 0.6F);
        double sr = radius * 0.78;
        int step = points % 2 == 1 ? 2 : (points == 6 ? 2 : 3);
        for (int i = 0; i < points; i++) {
            double a1 = spin + i * Math.PI * 2 / points;
            double a2 = spin + (i + step) * Math.PI * 2 / points;
            Vec3 p1 = center.add(u.scale(Math.cos(a1) * sr)).add(v.scale(Math.sin(a1) * sr));
            Vec3 p2 = center.add(u.scale(Math.cos(a2) * sr)).add(v.scale(Math.sin(a2) * sr));
            for (int s = 0; s <= 6; s++) {
                Vec3 p = p1.add(p2.subtract(p1).scale(s / 6.0));
                level.sendParticles(star, p.x, p.y, p.z, 1, 0, 0, 0, 0);
            }
        }
    }
}
