package common.cn.kafei.simukraft.network.city.enclave;

import common.cn.kafei.simukraft.SimuKraft;
import common.cn.kafei.simukraft.network.city.core.CityCoreAccessValidator;
import common.cn.kafei.simukraft.network.toast.InfoToastService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 飞地列表请求包：客户端请求指定城市核心的飞地列表与配置信息。
 * 服务端校验城市核心访问权限后回送 EnclaveListResponsePacket。
 */
@SuppressWarnings("null")
public record EnclaveListRequestPacket(BlockPos pos) implements CustomPacketPayload {
    public static final Type<EnclaveListRequestPacket> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SimuKraft.MOD_ID, "enclave_list_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, EnclaveListRequestPacket> STREAM_CODEC = StreamCodec.of(EnclaveListRequestPacket::encode, EnclaveListRequestPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(RegistryFriendlyByteBuf buffer, EnclaveListRequestPacket packet) {
        buffer.writeBlockPos(packet.pos());
    }

    public static EnclaveListRequestPacket decode(RegistryFriendlyByteBuf buffer) {
        return new EnclaveListRequestPacket(buffer.readBlockPos());
    }

    public static void handle(EnclaveListRequestPacket packet, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        if (!CityCoreAccessValidator.requireAccess(level, player, packet.pos())) {
            return;
        }
        EnclaveListResponsePacket response = EnclaveListResponsePacket.build(level, player, packet.pos());
        if (response == null) {
            InfoToastService.warning(player, Component.translatable("message.simukraft.city_core.not_found"));
            return;
        }
        EnclaveListResponsePacket.sendTo(player, response);
    }
}
