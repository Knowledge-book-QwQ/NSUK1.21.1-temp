package common.cn.kafei.simukraft.network.city.enclave;

import common.cn.kafei.simukraft.SimuKraft;
import common.cn.kafei.simukraft.network.clientbound.ClientboundNetworkBridge;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 飞地区块同步包：服务端向所有客户端广播当前维度的飞地区块归属。
 * 客户端据此在 Xaero 地图上以不同颜色标注飞地。
 */
@SuppressWarnings("null")
public record EnclaveSyncPacket(Map<UUID, Set<Long>> cityEnclaves) implements CustomPacketPayload {
    public static final Type<EnclaveSyncPacket> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SimuKraft.MOD_ID, "enclave_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, EnclaveSyncPacket> STREAM_CODEC = StreamCodec.of(EnclaveSyncPacket::encode, EnclaveSyncPacket::decode);

    public EnclaveSyncPacket {
        cityEnclaves = cityEnclaves == null ? Map.of() : Map.copyOf(cityEnclaves);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(RegistryFriendlyByteBuf buffer, EnclaveSyncPacket packet) {
        buffer.writeVarInt(packet.cityEnclaves().size());
        packet.cityEnclaves().forEach((cityId, chunks) -> {
            buffer.writeUUID(cityId);
            buffer.writeVarInt(chunks.size());
            chunks.forEach(buffer::writeLong);
        });
    }

    public static EnclaveSyncPacket decode(RegistryFriendlyByteBuf buffer) {
        int cityCount = buffer.readVarInt();
        Map<UUID, Set<Long>> cityEnclaves = new ConcurrentHashMap<>();
        for (int cityIndex = 0; cityIndex < cityCount; cityIndex++) {
            UUID cityId = buffer.readUUID();
            int chunkCount = buffer.readVarInt();
            Set<Long> chunks = ConcurrentHashMap.newKeySet();
            for (int chunkIndex = 0; chunkIndex < chunkCount; chunkIndex++) {
                chunks.add(buffer.readLong());
            }
            cityEnclaves.put(cityId, Set.copyOf(chunks));
        }
        return new EnclaveSyncPacket(Map.copyOf(cityEnclaves));
    }

    public static void handle(EnclaveSyncPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> ClientboundNetworkBridge.handleEnclaveSync(packet));
    }
}
