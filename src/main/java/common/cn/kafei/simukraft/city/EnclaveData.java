package common.cn.kafei.simukraft.city;

import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/**
 * 飞地数据记录：城市在非相邻区域拥有的区块。
 * 与普通城市区块的区别在于不要求与主城四向相邻，但需要支付更高购买价和每日维护费。
 */
public record EnclaveData(UUID cityId, long chunkLong, long purchaseTime, long lastMaintenanceTime, String name) {

    public EnclaveData {
        if (cityId == null) {
            throw new IllegalArgumentException("enclave cityId must not be null");
        }
        if (name == null) {
            name = "";
        }
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("CityId", cityId);
        tag.putLong("ChunkLong", chunkLong);
        tag.putLong("PurchaseTime", purchaseTime);
        tag.putLong("LastMaintenanceTime", lastMaintenanceTime);
        tag.putString("Name", name);
        return tag;
    }

    public static EnclaveData fromTag(CompoundTag tag) {
        return new EnclaveData(
                tag.getUUID("CityId"),
                tag.getLong("ChunkLong"),
                tag.getLong("PurchaseTime"),
                tag.getLong("LastMaintenanceTime"),
                tag.getString("Name"));
    }
}
