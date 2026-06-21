package common.cn.kafei.simukraft.storage;

import common.cn.kafei.simukraft.SimuKraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/**
 * 飞地表 SQLite 仓库：按维度隔离存储飞地区块记录。
 * 表结构：enclaves(city_id, chunk_long, dimension_id, purchase_time, last_maintenance_time, name)
 */
@SuppressWarnings("null")
public final class EnclaveSqliteRepository {
    private final SimuSqliteDatabase database;

    public EnclaveSqliteRepository(SimuSqliteDatabase database) {
        this.database = database;
    }

    public synchronized void saveAll(CompoundTag tag, String dimensionId) {
        try (Connection connection = database.openConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement del = connection.prepareStatement(
                    "DELETE FROM enclaves WHERE dimension_id = ?")) {
                del.setString(1, dimensionId);
                del.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO enclaves(city_id, chunk_long, dimension_id, purchase_time, last_maintenance_time, name) VALUES(?, ?, ?, ?, ?, ?)")) {
                ListTag list = tag.getList("Enclaves", CompoundTag.TAG_COMPOUND);
                for (int i = 0; i < list.size(); i++) {
                    CompoundTag e = list.getCompound(i);
                    statement.setString(1, e.getUUID("CityId").toString());
                    statement.setLong(2, e.getLong("ChunkLong"));
                    statement.setString(3, dimensionId);
                    statement.setLong(4, e.getLong("PurchaseTime"));
                    statement.setLong(5, e.getLong("LastMaintenanceTime"));
                    statement.setString(6, e.getString("Name"));
                    statement.addBatch();
                }
                statement.executeBatch();
                connection.commit();
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            }
        } catch (SQLException exception) {
            SimuKraft.LOGGER.error("Failed to save enclaves to SQLite", exception);
        }
    }

    public synchronized void upsert(CompoundTag enclaveTag, String dimensionId) {
        if (enclaveTag == null || !enclaveTag.hasUUID("CityId")) {
            return;
        }
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO enclaves(city_id, chunk_long, dimension_id, purchase_time, last_maintenance_time, name) " +
                             "VALUES(?, ?, ?, ?, ?, ?) ON CONFLICT(city_id, chunk_long, dimension_id) DO UPDATE SET " +
                             "purchase_time = excluded.purchase_time, " +
                             "last_maintenance_time = excluded.last_maintenance_time, " +
                             "name = excluded.name")) {
            statement.setString(1, enclaveTag.getUUID("CityId").toString());
            statement.setLong(2, enclaveTag.getLong("ChunkLong"));
            statement.setString(3, dimensionId);
            statement.setLong(4, enclaveTag.getLong("PurchaseTime"));
            statement.setLong(5, enclaveTag.getLong("LastMaintenanceTime"));
            statement.setString(6, enclaveTag.getString("Name"));
            statement.executeUpdate();
        } catch (SQLException exception) {
            SimuKraft.LOGGER.error("Failed to save enclave to SQLite", exception);
        }
    }

    public synchronized void delete(UUID cityId, long chunkLong, String dimensionId) {
        if (cityId == null) {
            return;
        }
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "DELETE FROM enclaves WHERE city_id = ? AND chunk_long = ? AND dimension_id = ?")) {
            statement.setString(1, cityId.toString());
            statement.setLong(2, chunkLong);
            statement.setString(3, dimensionId);
            statement.executeUpdate();
        } catch (SQLException exception) {
            SimuKraft.LOGGER.error("Failed to delete enclave from SQLite", exception);
        }
    }

    public synchronized void deleteCity(UUID cityId, String dimensionId) {
        if (cityId == null) {
            return;
        }
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "DELETE FROM enclaves WHERE city_id = ? AND dimension_id = ?")) {
            statement.setString(1, cityId.toString());
            statement.setString(2, dimensionId);
            statement.executeUpdate();
        } catch (SQLException exception) {
            SimuKraft.LOGGER.error("Failed to delete city enclaves from SQLite", exception);
        }
    }

    public synchronized void updateMaintenanceTime(UUID cityId, long chunkLong, long maintenanceTime, String dimensionId) {
        if (cityId == null) {
            return;
        }
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE enclaves SET last_maintenance_time = ? WHERE city_id = ? AND chunk_long = ? AND dimension_id = ?")) {
            statement.setLong(1, maintenanceTime);
            statement.setString(2, cityId.toString());
            statement.setLong(3, chunkLong);
            statement.setString(4, dimensionId);
            statement.executeUpdate();
        } catch (SQLException exception) {
            SimuKraft.LOGGER.error("Failed to update enclave maintenance time in SQLite", exception);
        }
    }

    public synchronized CompoundTag loadAll(String dimensionId) {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT city_id, chunk_long, purchase_time, last_maintenance_time, name " +
                             "FROM enclaves WHERE dimension_id = ? ORDER BY city_id, chunk_long")) {
            statement.setString(1, dimensionId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    CompoundTag e = new CompoundTag();
                    e.putUUID("CityId", UUID.fromString(rs.getString("city_id")));
                    e.putLong("ChunkLong", rs.getLong("chunk_long"));
                    e.putLong("PurchaseTime", rs.getLong("purchase_time"));
                    e.putLong("LastMaintenanceTime", rs.getLong("last_maintenance_time"));
                    e.putString("Name", rs.getString("name"));
                    list.add(e);
                }
            }
            tag.put("Enclaves", list);
            return list.isEmpty() ? null : tag;
        } catch (SQLException | IllegalArgumentException exception) {
            SimuKraft.LOGGER.error("Failed to load enclaves from SQLite", exception);
            return null;
        }
    }
}
