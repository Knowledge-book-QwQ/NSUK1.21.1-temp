package client.cn.kafei.simukraft.client.city;

import client.cn.kafei.simukraft.client.city.map.SimuMapStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 客户端飞地区块缓存：按维度存储飞地归属，供地图层以不同颜色标注飞地。
 * 与 ClientCityChunkCache 分离，避免主城区块与飞地颜色混淆。
 */
@OnlyIn(Dist.CLIENT)
public final class ClientEnclaveCache {
    private static final ClientEnclaveCache INSTANCE = new ClientEnclaveCache();
    private final Map<CacheScope, ScopeCache> scopedCaches = new ConcurrentHashMap<>();

    private ClientEnclaveCache() {
    }

    public static ClientEnclaveCache getInstance() {
        return INSTANCE;
    }

    // updateAll: 全量替换当前维度的飞地区块归属快照。
    public synchronized void updateAll(Map<UUID, Set<Long>> cityEnclaves) {
        ScopeCache scope = currentScopeCache();
        scope.allCityEnclaves.clear();
        cityEnclaves.forEach((cityId, chunks) -> scope.allCityEnclaves.put(cityId, Set.copyOf(new HashSet<>(chunks))));
        scope.rebuildIndex();
    }

    public Map<UUID, Set<Long>> getAllCityEnclaves() {
        return Map.copyOf(currentScopeCache().allCityEnclaves);
    }

    public Set<Long> getCityEnclaves(UUID cityId) {
        return currentScopeCache().allCityEnclaves.getOrDefault(cityId, Collections.emptySet());
    }

    public boolean isEnclave(long chunkLong) {
        return currentScopeCache().chunkOwnerIndex.containsKey(chunkLong);
    }

    public UUID getEnclaveOwner(long chunkLong) {
        return currentScopeCache().chunkOwnerIndex.get(chunkLong);
    }

    // regionHasEnclaves: O(1) 查询指定区域(32x32区块)是否包含飞地。
    public boolean regionHasEnclaves(int regionX, int regionZ) {
        long key = (long) regionX << 32 | Integer.toUnsignedLong(regionZ);
        return currentScopeCache().regionWithEnclaves.contains(key);
    }

    // getDataVersion: 供地图高亮器判断缓存是否失效。
    public int getDataVersion() {
        return currentScopeCache().dataVersion;
    }

    public synchronized void clear() {
        scopedCaches.remove(currentScope());
    }

    public synchronized void clearAllWorlds() {
        scopedCaches.clear();
    }

    private ScopeCache currentScopeCache() {
        return scopedCaches.computeIfAbsent(currentScope(), scope -> new ScopeCache());
    }

    private CacheScope currentScope() {
        Minecraft minecraft = Minecraft.getInstance();
        String worldId = SimuMapStorage.getCurrentWorldId();
        Level level = minecraft.level;
        String dimensionId = level == null ? "unknown" : dimensionToId(level.dimension());
        return new CacheScope(worldId, dimensionId);
    }

    private static String dimensionToId(ResourceKey<Level> dimension) {
        return dimension.location().getNamespace() + ":" + dimension.location().getPath();
    }

    private record CacheScope(String worldId, String dimensionId) {
    }

    private static final class ScopeCache {
        private final Map<UUID, Set<Long>> allCityEnclaves = new ConcurrentHashMap<>();
        private final Map<Long, UUID> chunkOwnerIndex = new ConcurrentHashMap<>();
        private volatile int dataVersion;
        private volatile Set<Long> regionWithEnclaves = Set.of();

        private void rebuildIndex() {
            chunkOwnerIndex.clear();
            allCityEnclaves.forEach((cityId, chunks) -> chunks.forEach(chunk -> chunkOwnerIndex.put(chunk, cityId)));
            Set<Long> regions = new HashSet<>();
            chunkOwnerIndex.keySet().forEach(chunk -> regions.add(
                    (long) (ChunkPos.getX(chunk) >> 5) << 32 | Integer.toUnsignedLong(ChunkPos.getZ(chunk) >> 5)));
            regionWithEnclaves = Set.copyOf(regions);
            dataVersion++;
        }
    }
}
