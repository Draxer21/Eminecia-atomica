package com.draxer.atomic;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Estado del servidor para el indicador de imbuición del propio jugador. */
record ImbuePayload(int element, long expiresAt, int duration) implements CustomPacketPayload {
    static final Type<ImbuePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(DraxAtomic.MOD_ID, "imbuement"));
    static final StreamCodec<ByteBuf, ImbuePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ImbuePayload::element,
            ByteBufCodecs.VAR_LONG, ImbuePayload::expiresAt,
            ByteBufCodecs.VAR_INT, ImbuePayload::duration,
            ImbuePayload::new);
    static final ImbuePayload EMPTY = new ImbuePayload(-1, 0, 0);

    @Override
    public Type<ImbuePayload> type() {
        return TYPE;
    }
}
