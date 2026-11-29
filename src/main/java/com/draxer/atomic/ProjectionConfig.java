package com.draxer.atomic;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Preferencia visual local del cliente para el renderizador de Proyección. */
public final class ProjectionConfig {
    private ProjectionConfig() {}

    public enum Quality {
        LIGHT,
        NORMAL,
        CINEMATIC
    }

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.EnumValue<Quality> QUALITY = BUILDER
            .comment("Calidad del renderizador 3D de Proyección: LIGHT, NORMAL o CINEMATIC.")
            .defineEnum("quality", Quality.NORMAL);
    private static final ModConfigSpec.DoubleValue AMPLITUDE = BUILDER
            .comment("Escala visual del haz, de 0.5 (fino) a 2.5 (muy amplio).")
            .defineInRange("amplitude", 1.6, 0.5, 2.5);
    private static final ModConfigSpec.DoubleValue IMPACT = BUILDER
            .comment("Intensidad visual del destello de impacto, de 0.5 a 2.5.")
            .defineInRange("impact_intensity", 1.5, 0.5, 2.5);

    public static final ModConfigSpec SPEC = BUILDER.build();

    public static Quality quality() {
        return SPEC.isLoaded() ? QUALITY.get() : Quality.NORMAL;
    }

    public static float amplitude() { return SPEC.isLoaded() ? AMPLITUDE.get().floatValue() : 1.6F; }
    public static float impact() { return SPEC.isLoaded() ? IMPACT.get().floatValue() : 1.5F; }
}
