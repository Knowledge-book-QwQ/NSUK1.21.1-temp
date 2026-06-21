package common.cn.kafei.simukraft.network.city.enclave;

import common.cn.kafei.simukraft.city.CityData;
import common.cn.kafei.simukraft.city.CityManager;
import common.cn.kafei.simukraft.city.EnclaveManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 飞地同步服务：向在线玩家推送当前维度的飞地区块归属快照。
 * 用于客户端地图层（Xaero）以不同颜色标注飞地。
 */
@SuppressWarnings("null")
public final class EnclaveSyncService {
    private EnclaveSyncService() {
    }

    // syncToPlayer: 向单个玩家同步飞地区块快照。
    public static void syncToPlayer(ServerPlayer player) {
        if (player == null || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        PacketDistributor.sendToPlayer(player, buildPacket(level));
    }

    // syncToAll: 向当前维度所有在线玩家同步飞地区块快照。
    public static void syncToAll(ServerLevel level) {
        if (level == null || level.getServer() == null) {
            return;
        }
        EnclaveSyncPacket packet = buildPacket(level);
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level().dimension().equals(level.dimension())) {
                PacketDistributor.sendToPlayer(player, packet);
            }
        }
    }

    private static EnclaveSyncPacket buildPacket(ServerLevel level) {
        CityManager cityManager = CityManager.get(level);
        EnclaveManager enclaveManager = EnclaveManager.get(level);
        Map<UUID, Set<Long>> cityEnclaves = new ConcurrentHashMap<>();
        for (CityData city : cityManager.allCities()) {
            Set<Long> chunks = enclaveManager.getCityEnclaves(city.cityId());
            if (!chunks.isEmpty()) {
                cityEnclaves.put(city.cityId(), Set.copyOf(chunks));
            }
        }
        return new EnclaveSyncPacket(Map.copyOf(cityEnclaves));
    }
}
