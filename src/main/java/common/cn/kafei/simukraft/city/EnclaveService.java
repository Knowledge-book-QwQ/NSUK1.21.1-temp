package common.cn.kafei.simukraft.city;

import common.cn.kafei.simukraft.config.ServerConfig;
import common.cn.kafei.simukraft.economy.EconomyService;
import common.cn.kafei.simukraft.economy.FinanceLedgerService;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 飞地服务：处理飞地购买、释放、查询业务规则。
 * 飞地允许城市拥有非相邻区块，但需要支付更高购买价和每日维护费。
 */
public final class EnclaveService {
    private EnclaveService() {
    }

    public static EnclaveResult buyEnclave(ServerLevel level, ServerPlayer player, CityData city, int chunkX, int chunkZ) {
        if (level == null || player == null || city == null) {
            return EnclaveResult.failed(Component.translatable("message.simukraft.enclave.claim_failed"));
        }
        if (!city.hasPermission(player.getUUID(), CityPermissionLevel.OFFICIAL)) {
            return EnclaveResult.failed(Component.translatable("message.simukraft.enclave.no_permission"));
        }
        EnclaveManager enclaveManager = EnclaveManager.get(level);
        CityChunkManager chunkManager = CityChunkManager.get(level);
        long chunkLong = ChunkPos.asLong(chunkX, chunkZ);
        // 已被任意城市或飞地占用则拒绝。
        if (chunkManager.getChunkOwner(chunkLong) != null || enclaveManager.getEnclaveOwner(chunkLong) != null) {
            return EnclaveResult.failed(Component.translatable("message.simukraft.enclave.already_claimed"));
        }
        // 飞地不能与主城相邻，相邻区块应走普通购买流程。
        if (chunkManager.isAdjacentToCity(city.cityId(), chunkLong)) {
            return EnclaveResult.failed(Component.translatable("message.simukraft.enclave.must_not_be_adjacent"));
        }
        int maxCount = ServerConfig.enclaveMaxCount();
        if (enclaveManager.getCityEnclaveCount(city.cityId()) >= maxCount) {
            return EnclaveResult.failed(Component.translatable("message.simukraft.enclave.max_count_reached", maxCount));
        }
        double price = ServerConfig.enclaveChunkPrice();
        if (!EconomyService.canAfford(level, city.cityId(), price)) {
            return EnclaveResult.failed(Component.translatable("message.simukraft.enclave.not_enough_funds", price));
        }
        if (!EconomyService.withdrawCityFunds(level, city.cityId(), player, price, "enclave_purchase")) {
            return EnclaveResult.failed(Component.translatable("message.simukraft.enclave.not_enough_funds", price));
        }
        long purchaseTime = level.getGameTime();
        EnclaveData enclave = new EnclaveData(city.cityId(), chunkLong, purchaseTime, purchaseTime, "");
        if (!enclaveManager.registerEnclave(enclave)) {
            // 注册失败则退款。
            EconomyService.depositCityFunds(level, city.cityId(), player, price, "enclave_purchase_refund");
            return EnclaveResult.failed(Component.translatable("message.simukraft.enclave.claim_failed"));
        }
        FinanceLedgerService.record(level, city.cityId(), player, -price, EconomyService.getCityBalance(level, city.cityId()), FinanceTransactionData.Type.EXPENSE, "enclave_purchase");
        return EnclaveResult.success(Component.translatable("message.simukraft.enclave.claimed", chunkX, chunkZ, price));
    }

    public static EnclaveResult releaseEnclave(ServerLevel level, ServerPlayer player, CityData city, int chunkX, int chunkZ) {
        if (level == null || player == null || city == null) {
            return EnclaveResult.failed(Component.translatable("message.simukraft.enclave.release_failed"));
        }
        if (!city.hasPermission(player.getUUID(), CityPermissionLevel.OFFICIAL)) {
            return EnclaveResult.failed(Component.translatable("message.simukraft.enclave.no_permission"));
        }
        EnclaveManager enclaveManager = EnclaveManager.get(level);
        long chunkLong = ChunkPos.asLong(chunkX, chunkZ);
        if (!city.cityId().equals(enclaveManager.getEnclaveOwner(chunkLong))) {
            return EnclaveResult.failed(Component.translatable("message.simukraft.enclave.not_owned"));
        }
        if (!enclaveManager.unregisterEnclave(city.cityId(), chunkLong)) {
            return EnclaveResult.failed(Component.translatable("message.simukraft.enclave.release_failed"));
        }
        return EnclaveResult.success(Component.translatable("message.simukraft.enclave.released", chunkX, chunkZ));
    }

    public static List<EnclaveData> listCityEnclaves(ServerLevel level, UUID cityId) {
        if (level == null || cityId == null) {
            return List.of();
        }
        return EnclaveManager.get(level).listCityEnclaves(cityId);
    }

    public static Optional<EnclaveData> findEnclave(ServerLevel level, int chunkX, int chunkZ) {
        if (level == null) {
            return Optional.empty();
        }
        long chunkLong = ChunkPos.asLong(chunkX, chunkZ);
        return Optional.ofNullable(EnclaveManager.get(level).getEnclave(chunkLong));
    }

    public static boolean isEnclave(ServerLevel level, long chunkLong) {
        if (level == null) {
            return false;
        }
        return EnclaveManager.get(level).isEnclave(chunkLong);
    }

    public record EnclaveResult(boolean success, Component message) {
        public static EnclaveResult success(Component message) {
            return new EnclaveResult(true, message);
        }

        public static EnclaveResult failed(Component message) {
            return new EnclaveResult(false, message);
        }
    }
}
