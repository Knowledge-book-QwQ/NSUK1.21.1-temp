package common.cn.kafei.simukraft.city;

import common.cn.kafei.simukraft.SimuKraft;
import common.cn.kafei.simukraft.config.ServerConfig;
import common.cn.kafei.simukraft.economy.EconomyService;
import common.cn.kafei.simukraft.economy.FinanceLedgerService;
import common.cn.kafei.simukraft.network.hud.HudSyncService;
import common.cn.kafei.simukraft.network.toast.InfoToastService;
import common.cn.kafei.simukraft.util.SaveScopedCacheKey;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 飞地维护费日结服务：每日窗口内对每个城市的飞地收取维护费。
 * 余额不足且超过宽限天数后自动释放飞地。
 */
@SuppressWarnings("null")
public final class EnclaveMaintenanceService {
    private static final long TICKS_PER_DAY = 24_000L;
    private static final long MAINTENANCE_WINDOW_TICKS = 1_200L;
    private static final ConcurrentMap<String, Long> LAST_PROCESSED_LEVEL_DAY = new ConcurrentHashMap<>();
    private static final ConcurrentMap<String, Long> LAST_COLLECTED_CITY_DAY = new ConcurrentHashMap<>();

    private EnclaveMaintenanceService() {
    }

    public static void tick(ServerLevel level) {
        if (level == null || level.isClientSide()) {
            return;
        }
        if (!isMaintenanceWindow(level)) {
            return;
        }
        long day = currentDay(level);
        String levelKey = SaveScopedCacheKey.levelKey(level) + "|enclave_maintenance_day";
        Long previous = LAST_PROCESSED_LEVEL_DAY.putIfAbsent(levelKey, day);
        if (previous != null && previous >= day) {
            return;
        }
        if (previous != null && !LAST_PROCESSED_LEVEL_DAY.replace(levelKey, previous, day)) {
            return;
        }
        processMaintenanceForDay(level, day);
    }

    private static void processMaintenanceForDay(ServerLevel level, long day) {
        EnclaveManager enclaveManager = EnclaveManager.get(level);
        CityManager cityManager = CityManager.get(level);
        Map<UUID, Double> feesByCity = new HashMap<>();
        Map<UUID, Integer> releasedByCity = new HashMap<>();
        double fee = ServerConfig.enclaveMaintenanceFee();
        int graceDays = ServerConfig.enclaveMaintenanceGraceDays();
        for (CityData city : cityManager.allCities()) {
            List<EnclaveData> enclaves = enclaveManager.listCityEnclaves(city.cityId());
            if (enclaves.isEmpty()) {
                continue;
            }
            double totalFee = EconomyService.normalizeAmount(fee * enclaves.size());
            if (totalFee > 0.0D) {
                collectCityMaintenance(level, city.cityId(), day, totalFee, feesByCity);
            }
            // 检查宽限期：余额为 0 且超过宽限天数则释放飞地。
            int released = releaseOverdueEnclaves(level, city.cityId(), day, graceDays, fee);
            if (released > 0) {
                releasedByCity.put(city.cityId(), released);
            }
        }
        notifyPlayers(level, feesByCity, releasedByCity);
    }

    private static void collectCityMaintenance(ServerLevel level, UUID cityId, long day, double amount, Map<UUID, Double> feesByCity) {
        String cityKey = SaveScopedCacheKey.levelKey(level) + "|enclave_city=" + cityId;
        Long previous = LAST_COLLECTED_CITY_DAY.putIfAbsent(cityKey, day);
        if (previous != null && previous >= day) {
            return;
        }
        if (previous != null && !LAST_COLLECTED_CITY_DAY.replace(cityKey, previous, day)) {
            return;
        }
        // 余额不足时不立即释放，进入宽限期等待后续检查。
        if (!EconomyService.withdrawCityFunds(level, cityId, null, amount, "enclave_maintenance", false)) {
            SimuKraft.LOGGER.debug("Simukraft: City {} cannot afford enclave maintenance {}", cityId, amount);
            return;
        }
        FinanceLedgerService.record(level, cityId, null, amount, EconomyService.getCityBalance(level, cityId), FinanceTransactionData.Type.EXPENSE, "enclave_maintenance");
        feesByCity.put(cityId, amount);
        // 更新所有飞地的最后维护时间。
        EnclaveManager enclaveManager = EnclaveManager.get(level);
        for (EnclaveData enclave : enclaveManager.listCityEnclaves(cityId)) {
            enclaveManager.updateMaintenanceTime(cityId, enclave.chunkLong(), level.getGameTime());
        }
        HudSyncService.syncToCityGroup(level, cityId, true);
    }

    private static int releaseOverdueEnclaves(ServerLevel level, UUID cityId, long day, int graceDays, double feePerEnclave) {
        if (graceDays <= 0) {
            return 0;
        }
        EnclaveManager enclaveManager = EnclaveManager.get(level);
        List<EnclaveData> enclaves = enclaveManager.listCityEnclaves(cityId);
        if (enclaves.isEmpty()) {
            return 0;
        }
        long currentGameTime = level.getGameTime();
        long graceTicks = graceDays * TICKS_PER_DAY;
        int released = 0;
        for (EnclaveData enclave : enclaves) {
            long overdueTicks = currentGameTime - enclave.lastMaintenanceTime();
            if (overdueTicks <= graceTicks) {
                continue;
            }
            if (enclaveManager.unregisterEnclave(cityId, enclave.chunkLong())) {
                released++;
                SimuKraft.LOGGER.info("Simukraft: Released overdue enclave {} of city {} (overdue {} ticks)", enclave.chunkLong(), cityId, overdueTicks);
            }
        }
        return released;
    }

    private static void notifyPlayers(ServerLevel level, Map<UUID, Double> feesByCity, Map<UUID, Integer> releasedByCity) {
        for (ServerPlayer player : level.players()) {
            UUID cityId = CityService.findPlayerCity(level, player.getUUID())
                    .map(CityData::cityId)
                    .orElse(null);
            if (cityId == null) {
                continue;
            }
            double fee = feesByCity.getOrDefault(cityId, 0.0D);
            int released = releasedByCity.getOrDefault(cityId, 0);
            if (fee > 0.0D || released > 0) {
                InfoToastService.warning(player, maintenanceSummary(fee, released));
                HudSyncService.syncToPlayer(player, true);
            }
        }
    }

    private static Component maintenanceSummary(double fee, int released) {
        return Component.translatable(
                "message.simukraft.enclave.maintenance_summary",
                String.format(Locale.ROOT, "%.2f", fee),
                released);
    }

    public static void clearServerCaches(MinecraftServer server) {
        String serverKey = SaveScopedCacheKey.serverKey(server);
        LAST_PROCESSED_LEVEL_DAY.keySet().removeIf(key -> key.startsWith(serverKey + "|"));
        LAST_COLLECTED_CITY_DAY.keySet().removeIf(key -> key.startsWith(serverKey + "|"));
    }

    private static boolean isMaintenanceWindow(ServerLevel level) {
        long time = Math.floorMod(level.getDayTime(), TICKS_PER_DAY);
        return time < MAINTENANCE_WINDOW_TICKS;
    }

    private static long currentDay(ServerLevel level) {
        return Math.max(1L, level.getDayTime() / TICKS_PER_DAY + 1L);
    }
}
