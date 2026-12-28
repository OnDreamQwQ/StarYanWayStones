package com.xingyan.waystones;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** YAML 数据存储：所有石碑记录 + 每个玩家的已激活列表。 */
public class WaystoneStore {
    private final StarYanWaystonesPlugin plugin;
    private final File file;
    private final Map<String, Waystone> byUid = new LinkedHashMap<>();
    private final Map<String, String> byPos = new LinkedHashMap<>();
    private final Map<UUID, LinkedHashSet<String>> activated = new LinkedHashMap<>();
    /** uid -> (玩家 UUID -> 仅自己可见的个人名称)。公共（GLOBAL）石碑不参与。 */
    private final Map<String, Map<UUID, String>> aliases = new LinkedHashMap<>();

    public WaystoneStore(StarYanWaystonesPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
    }

    public Collection<Waystone> all() {
        return byUid.values();
    }

    public Waystone byUid(String uid) {
        return uid == null ? null : byUid.get(uid);
    }

    public Waystone at(String world, int x, int y, int z) {
        String uid = byPos.get(Waystone.posKey(world, x, y, z));
        return uid == null ? null : byUid.get(uid);
    }

    public void add(Waystone w) {
        if (w.uid == null || w.uid.isEmpty()) w.uid = UUID.randomUUID().toString();
        Waystone old = byUid.get(w.uid);
        if (old != null) byPos.remove(old.posKey());
        byUid.put(w.uid, w);
        byPos.put(w.posKey(), w.uid);
    }

    public Waystone remove(String uid) {
        Waystone w = byUid.remove(uid);
        if (w == null) return null;
        byPos.remove(w.posKey());
        for (LinkedHashSet<String> set : activated.values()) set.remove(uid);
        aliases.remove(uid);
        return w;
    }

    /** 仅自己可见的个人名称；公共（GLOBAL）石碑固定使用公共名称。 */
    public String aliasOf(Waystone w, UUID player) {
        if (w == null || player == null || w.isGlobal()) return null;
        Map<UUID, String> map = aliases.get(w.uid);
        if (map == null) return null;
        String a = map.get(player);
        return (a == null || a.isBlank()) ? null : a;
    }

    /** 某玩家看到的目的地/列表名称：个人别名优先，否则用石碑公共名称。 */
    public String displayNameFor(Waystone w, Player player) {
        if (w == null) return "";
        String a = aliasOf(w, player == null ? null : player.getUniqueId());
        return a != null ? a : w.displayName();
    }

    public void setAlias(Waystone w, UUID player, String alias) {
        if (w == null || player == null || w.isGlobal()) return;
        if (alias == null || alias.isBlank()) {
            Map<UUID, String> map = aliases.get(w.uid);
            if (map != null) {
                map.remove(player);
                if (map.isEmpty()) aliases.remove(w.uid);
            }
            return;
        }
        aliases.computeIfAbsent(w.uid, k -> new LinkedHashMap<>()).put(player, alias);
    }

    public boolean isActivated(UUID player, Waystone w) {
        if (w == null) return false;
        if (w.isNormalWaystone() && w.isGlobal()) return true;
        LinkedHashSet<String> set = activated.get(player);
        return set != null && set.contains(w.uid);
    }

    /** 是否被任意玩家激活过（用于决定石碑的激活符文显示状态）。 */
    public boolean anyActivated(String uid) {
        if (uid == null) return false;
        for (LinkedHashSet<String> set : activated.values()) {
            if (set.contains(uid)) return true;
        }
        return false;
    }

    /** @return true 表示本次新激活 */
    public boolean activate(UUID player, String uid) {
        LinkedHashSet<String> set = activated.computeIfAbsent(player, k -> new LinkedHashSet<>());
        return set.add(uid);
    }

    public void forget(UUID player, String uid) {
        LinkedHashSet<String> set = activated.get(player);
        if (set != null) set.remove(uid);
    }

    public List<String> activatedRaw(UUID player) {
        LinkedHashSet<String> set = activated.get(player);
        return set == null ? new ArrayList<>() : new ArrayList<>(set);
    }

    /** 普通石碑目的地列表：已激活（或 GLOBAL）且非 SHARD_ONLY。 */
    public List<Waystone> selectionTargets(Player player) {
        List<Waystone> out = new ArrayList<>();
        LinkedHashSet<String> set = activated.get(player.getUniqueId());
        for (Waystone w : byUid.values()) {
            if (w.kind() != WaystoneKind.WAYSTONE) continue;
            if (w.isShardOnly()) continue;
            if (!w.isGlobal() && (set == null || !set.contains(w.uid))) continue;
            out.add(w);
        }
        return out;
    }

    public List<Waystone> sharestonesOfColor(String color) {
        List<Waystone> out = new ArrayList<>();
        if (color == null) return out;
        String suffix = "_sharestone";
        for (Waystone w : byUid.values()) {
            if (w.kind() != WaystoneKind.SHARESTONE) continue;
            if (color.equals(WaystoneKind.colorOf(w.typeId))) out.add(w);
        }
        return out;
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        ConfigurationSection root = yaml.createSection("waystones");
        for (Waystone w : byUid.values()) {
            ConfigurationSection s = root.createSection(w.uid);
            s.set("type", w.typeId);
            s.set("world", w.world);
            s.set("x", w.x);
            s.set("y", w.y);
            s.set("z", w.z);
            s.set("name", w.name);
            s.set("owner", w.owner);
            s.set("visibility", w.visibility);
            s.set("created", w.createdAt);
            if (w.shardType != null) {
                s.set("shard-type", w.shardType);
                s.set("shard-bound", w.shardBound);
                s.set("shard-placed", w.shardPlacedAt);
            }
            if (w.plateLocked) s.set("plate-locked", true);
        }
        ConfigurationSection players = yaml.createSection("players");
        for (Map.Entry<UUID, LinkedHashSet<String>> e : activated.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            players.set(e.getKey().toString(), new ArrayList<>(e.getValue()));
        }
        ConfigurationSection aliasRoot = yaml.createSection("aliases");
        for (Map.Entry<String, Map<UUID, String>> e : aliases.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            ConfigurationSection s = aliasRoot.createSection(e.getKey());
            for (Map.Entry<UUID, String> p : e.getValue().entrySet()) {
                s.set(p.getKey().toString(), p.getValue());
            }
        }
        try {
            if (!file.getParentFile().exists()) file.getParentFile().mkdirs();
            yaml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("保存 data.yml 失败: " + ex.getMessage());
        }
    }

    public void load() {
        byUid.clear();
        byPos.clear();
        activated.clear();
        aliases.clear();
        if (!file.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yaml.getConfigurationSection("waystones");
        if (root != null) {
            for (String uid : root.getKeys(false)) {
                ConfigurationSection s = root.getConfigurationSection(uid);
                if (s == null) continue;
                Waystone w = new Waystone();
                w.uid = uid;
                w.typeId = s.getString("type", "waystones:waystone");
                w.world = s.getString("world", "world");
                w.x = s.getInt("x");
                w.y = s.getInt("y");
                w.z = s.getInt("z");
                w.name = s.getString("name");
                w.owner = s.getString("owner");
                w.visibility = s.getString("visibility", "ACTIVATION");
                w.createdAt = s.getLong("created");
                w.shardType = s.getString("shard-type");
                w.shardBound = s.getString("shard-bound");
                w.shardPlacedAt = s.getLong("shard-placed");
                w.plateLocked = s.getBoolean("plate-locked", false);
                // 兼容旧版本：把旧数据里的 deepslate 占用状态迁移为封口落点
                if (w.isWarpPlate() && "deepslate".equals(w.shardType)) {
                    w.plateLocked = true;
                    w.shardType = null;
                    w.shardBound = null;
                    w.shardPlacedAt = 0L;
                }
                add(w);
            }
        }
        ConfigurationSection players = yaml.getConfigurationSection("players");
        if (players != null) {
            for (String key : players.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(key);
                    LinkedHashSet<String> set = new LinkedHashSet<>(players.getStringList(key));
                    activated.put(uuid, set);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        ConfigurationSection aliasRoot = yaml.getConfigurationSection("aliases");
        if (aliasRoot != null) {
            for (String uid : aliasRoot.getKeys(false)) {
                ConfigurationSection s = aliasRoot.getConfigurationSection(uid);
                if (s == null) continue;
                Map<UUID, String> map = new LinkedHashMap<>();
                for (String key : s.getKeys(false)) {
                    try {
                        String v = s.getString(key);
                        if (v != null && !v.isBlank()) map.put(UUID.fromString(key), v);
                    } catch (IllegalArgumentException ignored) {
                    }
                }
                if (!map.isEmpty()) aliases.put(uid, map);
            }
        }
    }
}