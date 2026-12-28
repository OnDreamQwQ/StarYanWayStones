package com.xingyan.waystones;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

/** 一个传送石碑 / 共享石碑 / 传送石座 / 传送石盘 的数据记录。 */
public class Waystone {
    public String uid;
    public String typeId;
    public String world;
    public int x, y, z;
    public String name;
    public String owner;
    public String visibility = "ACTIVATION";
    public long createdAt;

    // 传送石盘专用字段
    /** null=空, dormant=沉眠碎片共鸣中, attuned=共鸣碎片, crumbling=破碎的共鸣碎片。 */
    public String shardType;
    /** 共鸣/破碎碎片绑定的目标石盘 uid。 */
    public String shardBound;
    /** 沉眠碎片放入的时间（毫秒）。 */
    public long shardPlacedAt;
    /** 是否已用深板岩碎片封口（仅作为落点，不再接受/弹出碎片，也不会向外传送）。 */
    public boolean plateLocked;

    public WaystoneKind kind() {
        return WaystoneKind.kindOf(typeId);
    }

    public boolean isWarpPlate() {
        return kind() == WaystoneKind.WARP_PLATE;
    }

    public boolean isNormalWaystone() {
        return kind() == WaystoneKind.WAYSTONE;
    }

    public World bukkitWorld() {
        return world == null ? null : Bukkit.getWorld(world);
    }

    /** 方块（下半块 / 石盘块）中心。 */
    public Location center() {
        World w = bukkitWorld();
        return w == null ? null : new Location(w, x + 0.5, y + 0.5, z + 0.5);
    }

    /** 传送石盘上方的站立点。 */
    public Location plateStand() {
        World w = bukkitWorld();
        return w == null ? null : new Location(w, x + 0.5, y + 1.0, z + 0.5);
    }

    public String posKey() {
        return posKey(world, x, y, z);
    }

    public static String posKey(String world, int x, int y, int z) {
        return world + "|" + x + "|" + y + "|" + z;
    }

    public String displayName() {
        return (name != null && !name.isEmpty()) ? name : WaystoneKind.defaultName(typeId);
    }

    public boolean isGlobal() {
        return "GLOBAL".equals(visibility);
    }

    public boolean isShardOnly() {
        return "SHARD_ONLY".equals(visibility);
    }

    public boolean isOwner(String uuid) {
        return owner != null && owner.equals(uuid);
    }
}