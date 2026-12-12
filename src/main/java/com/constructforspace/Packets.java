package com.constructforspace;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import java.util.function.Consumer;

public final class Packets {
    private Packets() {}
    public static final int STATUS=0, GIVE=1, DUPLICATE=2, REGEN_ON=3, REGEN_OFF=4;
    // A client-only listener is attached during key registration. Common code contains no client classes.
    public static Consumer<Reply> clientReply = reply -> {};
    public record Request(int action, String itemId, int count, int slot) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ConstructForSpace.ID, "request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = new StreamCodec<>() {
            @Override public Request decode(RegistryFriendlyByteBuf b) {
                return new Request(b.readVarInt(), b.readUtf(256), b.readVarInt(), b.readVarInt());
            }
            @Override public void encode(RegistryFriendlyByteBuf b, Request r) {
                b.writeVarInt(r.action); b.writeUtf(r.itemId, 256); b.writeVarInt(r.count); b.writeVarInt(r.slot);
            }
        };
        @Override public Type<Request> type() { return TYPE; }
    }
    public record Reply(String status, int inserted, String itemId, boolean regeneration) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ConstructForSpace.ID, "reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = new StreamCodec<>() {
            @Override public Reply decode(RegistryFriendlyByteBuf b) {
                return new Reply(b.readUtf(32), b.readVarInt(), b.readUtf(256), b.readBoolean());
            }
            @Override public void encode(RegistryFriendlyByteBuf b, Reply r) {
                b.writeUtf(r.status, 32); b.writeVarInt(r.inserted); b.writeUtf(r.itemId, 256); b.writeBoolean(r.regeneration);
            }
        };
        @Override public Type<Reply> type() { return TYPE; }
    }
}
