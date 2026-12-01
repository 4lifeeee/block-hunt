package life.four.blockhunt;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public final class BlockHuntNetworking {
    private BlockHuntNetworking() {}

    public record StatePayload(String json) implements CustomPayload {
        public static final Id<StatePayload> ID = new Id<>(Identifier.of(BlockHuntMod.MOD_ID, "state"));
        public static final PacketCodec<RegistryByteBuf, StatePayload> CODEC = PacketCodec.tuple(
                PacketCodecs.STRING, StatePayload::json, StatePayload::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public record OpenMenuPayload(String json) implements CustomPayload {
        public static final Id<OpenMenuPayload> ID = new Id<>(Identifier.of(BlockHuntMod.MOD_ID, "open_menu"));
        public static final PacketCodec<RegistryByteBuf, OpenMenuPayload> CODEC = PacketCodec.tuple(
                PacketCodecs.STRING, OpenMenuPayload::json, OpenMenuPayload::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public record ActionPayload(String action) implements CustomPayload {
        public static final Id<ActionPayload> ID = new Id<>(Identifier.of(BlockHuntMod.MOD_ID, "action"));
        public static final PacketCodec<RegistryByteBuf, ActionPayload> CODEC = PacketCodec.tuple(
                PacketCodecs.STRING, ActionPayload::action, ActionPayload::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }
}
