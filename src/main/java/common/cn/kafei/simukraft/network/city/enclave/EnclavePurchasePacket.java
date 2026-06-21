package common.cn.kafei.simukraft.network.city.enclave;

import common.cn.kafei.simukraft.SimuKraft;
import common.cn.kafei.simukraft.city.CityService;
import common.cn.kafei.simukraft.city.EnclaveService;
import common.cn.kafei.simukraft.city.group.CityGroupMessageService;
import common.cn.kafei.simukraft.network.city.core.CityCoreAccessValidator;
import common.cn.kafei.simukraft.network.hud.HudSyncService;
import common.cn.kafei.simukraft.network.toast.InfoToastService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 飞地购买包：客户端请求为当前城市购买非相邻区块作为飞地。
 * 服务端校验权限、资金、占用与上限后写入飞地缓存并同步 SQLite。
 */
@SuppressWarnings("null")
public record EnclavePurchasePacket(BlockPos pos, int chunkX, int chunkZ) implements CustomPacketPayload {
    public static final Type<EnclavePurchasePacket> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SimuKraft.MOD_ID, "enclave_purchase"));
    public static final StreamCodec<RegistryFriendlyByteBuf, EnclavePurchasePacket> STREAM_CODEC = StreamCodec.of(EnclavePurchasePacket::encode, EnclavePurchasePacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(RegistryFriendlyByteBuf buffer, EnclavePurchasePacket packet) {
        buffer.writeBlockPos(packet.pos());
        buffer.writeVarInt(packet.chunkX());
        buffer.writeVarInt(packet.chunkZ());
    }

    public static EnclavePurchasePacket decode(RegistryFriendlyByteBuf buffer) {
        return new EnclavePurchasePacket(buffer.readBlockPos(), buffer.readVarInt(), buffer.readVarInt());
    }

    public static void handle(EnclavePurchasePacket packet, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        if (!CityCoreAccessValidator.canAccess(level, player, packet.pos())) {
            return;
        }
        CityService.findCityByCorePos(level, packet.pos()).ifPresent(city -> {
            EnclaveService.EnclaveResult result = EnclaveService.buyEnclave(level, player, city, packet.chunkX(), packet.chunkZ());
            if (result.success()) {
                CityGroupMessageService.successToCity(level, city.cityId(), result.message());
                EnclaveSyncService.syncToAll(level);
            } else {
                InfoToastService.warning(player, result.message());
            }
            EnclaveListResponsePacket response = EnclaveListResponsePacket.build(level, player, packet.pos());
            if (response != null) {
                EnclaveListResponsePacket.sendTo(player, response);
            }
            HudSyncService.syncToCityGroup(level, city.cityId(), true);
        });
    }
}
