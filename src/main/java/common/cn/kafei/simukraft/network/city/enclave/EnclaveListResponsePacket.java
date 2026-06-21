package common.cn.kafei.simukraft.network.city.enclave;

import common.cn.kafei.simukraft.SimuKraft;
import common.cn.kafei.simukraft.city.CityData;
import common.cn.kafei.simukraft.city.CityService;
import common.cn.kafei.simukraft.city.EnclaveData;
import common.cn.kafei.simukraft.city.EnclaveService;
import common.cn.kafei.simukraft.config.ServerConfig;
import common.cn.kafei.simukraft.economy.EconomyService;
import common.cn.kafei.simukraft.network.clientbound.ClientboundNetworkBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 飞地列表响应包：服务端向客户端推送飞地列表、城市余额与配置项。
 * 客户端据此渲染飞地管理页。
 */
@SuppressWarnings("null")
public record EnclaveListResponsePacket(BlockPos pos,
                                        UUID cityId,
                                        String cityName,
                                        List<EnclaveEntry> enclaves,
                                        int maxCount,
                                        double chunkPrice,
                                        double maintenanceFee,
                                        double currentBalance) implements CustomPacketPayload {
    public static final Type<EnclaveListResponsePacket> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SimuKraft.MOD_ID, "enclave_list_response"));
    public static final StreamCodec<RegistryFriendlyByteBuf, EnclaveListResponsePacket> STREAM_CODEC = StreamCodec.of(EnclaveListResponsePacket::encode, EnclaveListResponsePacket::decode);

    public EnclaveListResponsePacket {
        enclaves = enclaves == null ? List.of() : List.copyOf(enclaves);
        cityName = cityName == null ? "" : cityName;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(RegistryFriendlyByteBuf buffer, EnclaveListResponsePacket packet) {
        buffer.writeBlockPos(packet.pos());
        buffer.writeUUID(packet.cityId());
        buffer.writeUtf(packet.cityName(), 64);
        buffer.writeVarInt(packet.enclaves().size());
        for (EnclaveEntry entry : packet.enclaves()) {
            buffer.writeVarInt(entry.chunkX());
            buffer.writeVarInt(entry.chunkZ());
            buffer.writeLong(entry.purchaseTime());
            buffer.writeLong(entry.lastMaintenanceTime());
            buffer.writeUtf(entry.name(), 64);
        }
        buffer.writeVarInt(packet.maxCount());
        buffer.writeDouble(packet.chunkPrice());
        buffer.writeDouble(packet.maintenanceFee());
        buffer.writeDouble(packet.currentBalance());
    }

    public static EnclaveListResponsePacket decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        UUID cityId = buffer.readUUID();
        String cityName = buffer.readUtf(64);
        int size = buffer.readVarInt();
        List<EnclaveEntry> enclaves = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            enclaves.add(new EnclaveEntry(
                    buffer.readVarInt(),
                    buffer.readVarInt(),
                    buffer.readLong(),
                    buffer.readLong(),
                    buffer.readUtf(64)));
        }
        int maxCount = buffer.readVarInt();
        double chunkPrice = buffer.readDouble();
        double maintenanceFee = buffer.readDouble();
        double currentBalance = buffer.readDouble();
        return new EnclaveListResponsePacket(pos, cityId, cityName, enclaves, maxCount, chunkPrice, maintenanceFee, currentBalance);
    }

    public static void handle(EnclaveListResponsePacket packet, IPayloadContext context) {
        context.enqueueWork(() -> ClientboundNetworkBridge.handleEnclaveListResponse(packet));
    }

    // build: 服务端组装飞地列表响应，找不到城市时返回 null。
    public static EnclaveListResponsePacket build(ServerLevel level, ServerPlayer player, BlockPos pos) {
        if (level == null || player == null || pos == null) {
            return null;
        }
        return CityService.findCityByCorePos(level, pos)
                .map(city -> buildFromCity(level, city))
                .orElse(null);
    }

    private static EnclaveListResponsePacket buildFromCity(ServerLevel level, CityData city) {
        List<EnclaveData> datas = EnclaveService.listCityEnclaves(level, city.cityId());
        List<EnclaveEntry> entries = new ArrayList<>(datas.size());
        for (EnclaveData data : datas) {
            int chunkX = ChunkPos.getX(data.chunkLong());
            int chunkZ = ChunkPos.getZ(data.chunkLong());
            entries.add(new EnclaveEntry(chunkX, chunkZ, data.purchaseTime(), data.lastMaintenanceTime(), data.name()));
        }
        double balance = EconomyService.getCityBalance(level, city.cityId());
        return new EnclaveListResponsePacket(
                city.cityCorePos(),
                city.cityId(),
                city.cityName(),
                entries,
                ServerConfig.enclaveMaxCount(),
                ServerConfig.enclaveChunkPrice(),
                ServerConfig.enclaveMaintenanceFee(),
                balance);
    }

    // sendTo: 向指定玩家发送飞地列表响应。
    public static void sendTo(ServerPlayer player, EnclaveListResponsePacket packet) {
        PacketDistributor.sendToPlayer(player, packet);
    }

    public record EnclaveEntry(int chunkX, int chunkZ, long purchaseTime, long lastMaintenanceTime, String name) {
    }
}
