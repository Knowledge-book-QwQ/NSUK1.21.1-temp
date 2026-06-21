package common.cn.kafei.simukraft.city;

import common.cn.kafei.simukraft.SimuKraft;
import common.cn.kafei.simukraft.storage.SimuSqliteStorage;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 飞地管理器：按维度维护飞地内存缓存，双写 SQLite。
 * cityEnclaves 按城市取飞地列表，chunkEnclaveIndex 按区块反查飞地归属。
 */
@SuppressWarnings("null")
public final class EnclaveManager extends SavedData {
    private static final String DATA_NAME = SimuKraft.MOD_ID + "_enclaves";

    private final ConcurrentMap<UUID, Set<Long>> cityEnclaves = new ConcurrentHashMap<>();
    private final ConcurrentMap<Long, UUID> chunkEnclaveIndex = new ConcurrentHashMap<>();
    private final ConcurrentMap<Long, EnclaveData> enclaveDetails = new ConcurrentHashMap<>();
    private volatile boolean sqliteLoaded;
    private volatile ServerLevel level;

    public static EnclaveManager get(ServerLevel level) {
        EnclaveManager manager = level.getDataStorage().computeIfAbsent(new Factory<>(EnclaveManager::new, EnclaveManager::load, null), DATA_NAME);
        manager.level = level;
        manager.loadFromSqlite(level);
        return manager;
    }

    private static EnclaveManager load(CompoundTag tag, HolderLookup.Provider registries) {
        EnclaveManager manager = new EnclaveManager();
        ListTag list = tag.getList("Enclaves", CompoundTag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            EnclaveData data = EnclaveData.fromTag(list.getCompound(i));
            manager.cityEnclaves.computeIfAbsent(data.cityId(), id -> ConcurrentHashMap.newKeySet()).add(data.chunkLong());
            manager.chunkEnclaveIndex.put(data.chunkLong(), data.cityId());
            manager.enclaveDetails.put(data.chunkLong(), data);
        }
        return manager;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        enclaveDetails.values().forEach(data -> list.add(data.toTag()));
        tag.put("Enclaves", list);
        return tag;
    }

    public synchronized void saveToSqlite(ServerLevel level) {
        if (level == null) {
            return;
        }
        SimuSqliteStorage.saveEnclaves(level, save(new CompoundTag(), level.registryAccess()));
    }

    public synchronized void reloadFromSqlite(ServerLevel level) {
        CompoundTag existing = SimuSqliteStorage.loadEnclaves(level);
        if ((existing == null || existing.isEmpty()) && !enclaveDetails.isEmpty()) {
            saveToSqlite(level);
        }
        cityEnclaves.clear();
        chunkEnclaveIndex.clear();
        enclaveDetails.clear();
        sqliteLoaded = false;
        loadFromSqlite(level);
    }

    private synchronized void loadFromSqlite(ServerLevel level) {
        if (sqliteLoaded) {
            return;
        }
        sqliteLoaded = true;
        CompoundTag sqliteTag = SimuSqliteStorage.loadEnclaves(level);
        if (sqliteTag == null || sqliteTag.isEmpty()) {
            return;
        }
        EnclaveManager loaded = load(sqliteTag, level.registryAccess());
        cityEnclaves.clear();
        chunkEnclaveIndex.clear();
        enclaveDetails.clear();
        cityEnclaves.putAll(loaded.cityEnclaves);
        chunkEnclaveIndex.putAll(loaded.chunkEnclaveIndex);
        enclaveDetails.putAll(loaded.enclaveDetails);
    }

    private void saveEnclaveIncremental(EnclaveData data) {
        ServerLevel targetLevel = level;
        if (targetLevel != null && data != null) {
            SimuSqliteStorage.saveEnclave(targetLevel, data.toTag());
        }
    }

    private void deleteEnclaveIncremental(UUID cityId, long chunkLong) {
        ServerLevel targetLevel = level;
        if (targetLevel != null && cityId != null) {
            SimuSqliteStorage.deleteEnclave(targetLevel, cityId, chunkLong);
        }
    }

    private void updateMaintenanceTimeIncremental(UUID cityId, long chunkLong, long maintenanceTime) {
        ServerLevel targetLevel = level;
        if (targetLevel != null && cityId != null) {
            SimuSqliteStorage.updateEnclaveMaintenanceTime(targetLevel, cityId, chunkLong, maintenanceTime);
        }
    }

    public synchronized boolean registerEnclave(EnclaveData data) {
        if (data == null || data.cityId() == null) {
            return false;
        }
        if (chunkEnclaveIndex.containsKey(data.chunkLong())) {
            return false;
        }
        cityEnclaves.computeIfAbsent(data.cityId(), id -> ConcurrentHashMap.newKeySet()).add(data.chunkLong());
        chunkEnclaveIndex.put(data.chunkLong(), data.cityId());
        enclaveDetails.put(data.chunkLong(), data);
        saveEnclaveIncremental(data);
        setDirty();
        return true;
    }

    public synchronized boolean unregisterEnclave(UUID cityId, long chunkLong) {
        if (cityId == null || !cityId.equals(chunkEnclaveIndex.get(chunkLong))) {
            return false;
        }
        Set<Long> chunks = cityEnclaves.get(cityId);
        if (chunks == null) {
            return false;
        }
        chunks.remove(chunkLong);
        chunkEnclaveIndex.remove(chunkLong);
        enclaveDetails.remove(chunkLong);
        deleteEnclaveIncremental(cityId, chunkLong);
        setDirty();
        return true;
    }

    public synchronized void updateMaintenanceTime(UUID cityId, long chunkLong, long maintenanceTime) {
        if (cityId == null || !cityId.equals(chunkEnclaveIndex.get(chunkLong))) {
            return;
        }
        EnclaveData existing = enclaveDetails.get(chunkLong);
        if (existing == null) {
            return;
        }
        EnclaveData updated = new EnclaveData(existing.cityId(), existing.chunkLong(), existing.purchaseTime(), maintenanceTime, existing.name());
        enclaveDetails.put(chunkLong, updated);
        updateMaintenanceTimeIncremental(cityId, chunkLong, maintenanceTime);
        setDirty();
    }

    public UUID getEnclaveOwner(long chunkLong) {
        return chunkEnclaveIndex.get(chunkLong);
    }

    public boolean isEnclave(long chunkLong) {
        return chunkEnclaveIndex.containsKey(chunkLong);
    }

    public EnclaveData getEnclave(long chunkLong) {
        return enclaveDetails.get(chunkLong);
    }

    public Set<Long> getCityEnclaves(UUID cityId) {
        Set<Long> chunks = cityEnclaves.get(cityId);
        return chunks == null ? Collections.emptySet() : Collections.unmodifiableSet(chunks);
    }

    public int getCityEnclaveCount(UUID cityId) {
        Set<Long> chunks = cityEnclaves.get(cityId);
        return chunks == null ? 0 : chunks.size();
    }

    public List<EnclaveData> listCityEnclaves(UUID cityId) {
        Set<Long> chunks = cityEnclaves.get(cityId);
        if (chunks == null || chunks.isEmpty()) {
            return List.of();
        }
        List<EnclaveData> result = new ArrayList<>(chunks.size());
        for (Long chunkLong : chunks) {
            EnclaveData data = enclaveDetails.get(chunkLong);
            if (data != null) {
                result.add(data);
            }
        }
        return Collections.unmodifiableList(result);
    }

    public synchronized void releaseCityEnclaves(UUID cityId) {
        Set<Long> chunks = cityEnclaves.remove(cityId);
        if (chunks == null) {
            return;
        }
        chunks.forEach(chunk -> {
            chunkEnclaveIndex.remove(chunk);
            enclaveDetails.remove(chunk);
        });
        ServerLevel targetLevel = level;
        if (targetLevel != null && cityId != null) {
            SimuSqliteStorage.deleteCityEnclaves(targetLevel, cityId);
        }
        setDirty();
    }
}
