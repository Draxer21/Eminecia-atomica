package com.draxer.atomic;

import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Mensajes del sistema de magia. */
public final class MagicPayloads {
    private MagicPayloads() {}

    public static final int CAST = 0;
    public static final int NEXT = 1;
    public static final int PREV = 2;
    public static final int COMPRESS_START = 3;
    public static final int COMPRESS_STOP = 4;
    public static final int BUY = 5;
    public static final int SELECT = 6;
    /** La tecla de lanzar se mantiene presionada / se suelta (hechizos continuos). */
    public static final int HOLD_START = 7;
    public static final int HOLD_STOP = 8;
    /** Jurar o romper un juramento (arg = índice del juramento). */
    public static final int VOW = 30;
    public static final int SELECT_FAVORITE = 9;
    public static final int SELECT_CONTROL = 10;
    public static final int SELECT_MEDITATION_FOCUS = 11;

    public record FavoriteAssignment(int slot, int choice) implements CustomPacketPayload {
        static final Type<FavoriteAssignment> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "magic_favorite"));
        static final StreamCodec<ByteBuf, FavoriteAssignment> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, FavoriteAssignment::slot,
                ByteBufCodecs.VAR_INT, FavoriteAssignment::choice,
                FavoriteAssignment::new);

        @Override
        public Type<FavoriteAssignment> type() {
            return TYPE;
        }

        static void handle(FavoriteAssignment payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                MagicFavorites.assign(player, payload.slot(), payload.choice());
            }
        }
    }

    /** Cliente → servidor: una tecla o un botón de la pantalla de habilidades. */
    public record Action(int action, int arg) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<Action> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "magic_action"));
        public static final StreamCodec<ByteBuf, Action> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Action::action,
                ByteBufCodecs.VAR_INT, Action::arg,
                Action::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        static void handle(Action payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) Magic.handle(player, payload.action(), payload.arg());
        }
    }

    /** Servidor → cliente: estado de magia para el HUD y la pantalla de habilidades. */
    public record Sync(int spell, int compression, int toggles, int points, int xp, List<Integer> levels) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<Sync> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "magic_sync"));
        public static final StreamCodec<ByteBuf, Sync> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Sync::spell,
                ByteBufCodecs.VAR_INT, Sync::compression,
                ByteBufCodecs.VAR_INT, Sync::toggles,
                ByteBufCodecs.VAR_INT, Sync::points,
                ByteBufCodecs.VAR_INT, Sync::xp,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()), Sync::levels,
                Sync::new);

        public static volatile Sync latest = new Sync(0, 0, 0, 0, 0, List.of());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private int tail(int i, int fallback) {
            int n = MagicState.Upgrade.values().length + 1 + i;
            return levels.size() > n ? levels.get(n) : fallback;
        }

        /** Fatiga del cuerpo (0-100). */
        public int fatigue() {
            return tail(0, 0);
        }

        /** Versos cantados ahora (-1 si no está cantando). */
        public int verses() {
            return tail(1, -1);
        }

        /** Juramentos tomados (bits de MageBody.Vow). */
        public int vows() {
            return tail(2, 0);
        }

        public boolean sealed() {
            return tail(3, 0) != 0;
        }

        /** Niveles extra de tolerancia a la compresión (va al final de la lista). */
        public int tolerance() {
            int n = MagicState.Upgrade.values().length;
            return levels.size() > n ? levels.get(n) : 0;
        }

        public int level(MagicState.Upgrade upgrade) {
            return upgrade.ordinal() < levels.size() ? levels.get(upgrade.ordinal()) : 0;
        }

        public boolean on(MagicState.Spell spell) {
            return (toggles & spell.bit()) != 0;
        }
    }

    /**
     * Servidor → cliente: lo que el jugador sabe. {@code mastery}: experiencia de maestría de cada
     * hechizo en el orden de {@link MagicState.Spell}, o -1 si no lo conoce. {@code woven}: por cada
     * espacio de tejido, cuántas piezas tiene y luego sus hechizos (ordinales).
     */
    public record Knowledge(int stability, int weave, List<Integer> mastery, List<Integer> woven, List<Integer> favorites,
                            int projectionControl, int meditationFocus) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<Knowledge> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "magic_knowledge"));
        public static final StreamCodec<ByteBuf, Knowledge> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Knowledge::stability,
                ByteBufCodecs.VAR_INT, Knowledge::weave,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()), Knowledge::mastery,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()), Knowledge::woven,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(MagicFavorites.SLOTS)), Knowledge::favorites,
                ByteBufCodecs.VAR_INT, Knowledge::projectionControl,
                ByteBufCodecs.VAR_INT, Knowledge::meditationFocus,
                Knowledge::new);

        public static volatile Knowledge latest = new Knowledge(0, -1, List.of(), List.of(), List.of(), 0, -1);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public boolean knows(MagicState.Spell spell) {
            return spell.ordinal() >= mastery.size() || mastery.get(spell.ordinal()) >= 0;
        }

        public int masteryXp(MagicState.Spell spell) {
            return spell.ordinal() < mastery.size() ? Math.max(0, mastery.get(spell.ordinal())) : 0;
        }

        /** Índices crudos de las piezas de un espacio (hechizos, y elementos como 100 + índice). */
        private List<Integer> raw(int slot) {
            int i = 0;
            for (int s = 0; i < woven.size(); s++) {
                int n = woven.get(i);
                if (s == slot) return woven.subList(i + 1, Math.min(woven.size(), i + 1 + n));
                i += n + 1;
            }
            return List.of();
        }

        /** Los hechizos del hechizo tejido de un espacio. */
        public List<MagicState.Spell> woven(int slot) {
            List<MagicState.Spell> parts = new java.util.ArrayList<>();
            for (int o : raw(slot)) if (o < SpellWeaver.ELEMENT_OFFSET && o < MagicState.Spell.values().length) parts.add(MagicState.Spell.values()[o]);
            return parts;
        }

        /** Los elementos del hechizo tejido de un espacio. */
        public List<Element> wovenElements(int slot) {
            List<Element> parts = new java.util.ArrayList<>();
            for (int o : raw(slot)) {
                if (o >= SpellWeaver.ELEMENT_OFFSET && o - SpellWeaver.ELEMENT_OFFSET < Element.values().length) {
                    parts.add(Element.values()[o - SpellWeaver.ELEMENT_OFFSET]);
                }
            }
            return parts;
        }
    }

    /** Servidor → cliente: elementos que conoces, tu afinidad y la maestría de cada elemento (-1 = no lo conoces). */
    public record Elements(int known, int affinity, List<Integer> mastery) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<Elements> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "magic_elements"));
        public static final StreamCodec<ByteBuf, Elements> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Elements::known,
                ByteBufCodecs.VAR_INT, Elements::affinity,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()), Elements::mastery,
                Elements::new);

        public static volatile Elements latest = new Elements(0, -1, List.of());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public boolean knows(Element element) {
            return (known & element.bit()) != 0;
        }

        public int masteryXp(Element element) {
            return element.ordinal() < mastery.size() ? Math.max(0, mastery.get(element.ordinal())) : 0;
        }
    }

    /** Cliente → servidor: guarda un hechizo tejido (piezas vacías = borrar el espacio). */
    public record Weave(int slot, List<Integer> parts) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<Weave> TYPE =
                new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "magic_weave"));
        public static final StreamCodec<ByteBuf, Weave> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Weave::slot,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()), Weave::parts,
                Weave::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        static void handle(Weave payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) SpellWeaver.save(player, payload.slot(), payload.parts());
        }
    }
}
