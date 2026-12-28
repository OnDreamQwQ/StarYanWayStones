package com.xingyan.waystones;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 每 tick 运行：沉眠碎片共鸣转化 + 玩家站上传送石盘后自动传送。 */
public class WarpPlateTask extends BukkitRunnable {
    private static class Tracker {
        String uid;
        int ticks;
        int warnCooldown;
    }

    private final StarYanWaystonesPlugin plugin;
    private final Map<UUID, Tracker> trackers = new HashMap<>();

    public WarpPlateTask(StarYanWaystonesPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        long now = System.currentTimeMillis();

        // 1) 沉眠碎片 -> 弹出共鸣碎片（绑定本石盘），石盘恢复为空
        for (Waystone w : new ArrayList<>(plugin.store.all())) {
            if (w.kind() != WaystoneKind.WARP_PLATE) continue;
            boolean legacySelfBound = "attuned".equals(w.shardType) && w.uid.equals(w.shardBound);
            boolean dormantDone = "dormant".equals(w.shardType)
                    && w.shardPlacedAt > 0 && now - w.shardPlacedAt >= plugin.warpPlateAttuneTicks * 50L;
            if (!legacySelfBound && !dormantDone) continue;
            w.shardType = null;
            w.shardBound = null;
            w.shardPlacedAt = 0L;
            plugin.store.save();
            World bw = w.bukkitWorld();
            Location stand = w.plateStand();
            if (bw != null && stand != null) {
                ItemStack shard = plugin.itemUse.buildShardItem("attuned", w.uid);
                if (shard != null) bw.dropItemNaturally(stand.clone().add(0, -0.2, 0), shard);
                Location l = stand.clone().add(0, -0.3, 0);
                bw.playSound(l, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.15f);
                bw.spawnParticle(Particle.END_ROD, l, 14, 0.25, 0.2, 0.25, 0.02);
                for (Player near : bw.getPlayers()) {
                    if (near.getLocation().distanceSquared(l) <= 16.0 * 16.0) {
                        near.sendMessage(plugin.messages.prefixed("warp_plate_shard_popped"));
                    }
                }
            }
        }

        // 2) 站上石盘触发传送
        Set<UUID> online = new HashSet<>();
        for (Player p : new ArrayList<>(Bukkit.getOnlinePlayers())) {
            UUID id = p.getUniqueId();
            online.add(id);
            Location loc = p.getLocation();
            int bx = loc.getBlockX();
            int by = loc.getBlockY();
            int bz = loc.getBlockZ();
            String wn = p.getWorld().getName();
            Waystone plate = plugin.store.at(wn, bx, by, bz);
            if (plate == null || plate.kind() != WaystoneKind.WARP_PLATE) {
                plate = plugin.store.at(wn, bx, by - 1, bz);
            }
            if (plate == null || plate.kind() != WaystoneKind.WARP_PLATE || !plugin.teleport.isIntact(plate)) {
                trackers.remove(id);
                continue;
            }
            // 石盘是无碰撞的 lower_tripwire 状态：玩家站在石盘所在格或其正上方都算踩在石盘上
            if (loc.getY() < plate.y - 0.05 || loc.getY() > plate.y + 2.05) {
                trackers.remove(id);
                continue;
            }
            if (plate.plateLocked || plate.shardType == null || "dormant".equals(plate.shardType)) {
                trackers.remove(id);
                continue;
            }
            if (!("attuned".equals(plate.shardType) || "crumbling".equals(plate.shardType))) {
                trackers.remove(id);
                continue;
            }
            if (plate.shardBound == null || plate.shardBound.equals(plate.uid)) {
                trackers.remove(id);
                continue;
            }
            Waystone target = plugin.store.byUid(plate.shardBound);
            boolean valid = target != null && target.isWarpPlate() && plugin.teleport.resolveDestination(target) != null;
            if (!valid) {
                Tracker tr = trackers.get(id);
                if (tr == null || !plate.uid.equals(tr.uid)) {
                    tr = new Tracker();
                    tr.uid = plate.uid;
                    trackers.put(id, tr);
                }
                tr.ticks = 0;
                if (tr.warnCooldown <= 0) {
                    Waystone bound = plugin.store.byUid(plate.shardBound);
                    if (bound == null) p.sendActionBar(plugin.messages.text("warp_plate_no_target"));
                    else p.sendActionBar(plugin.messages.text("warp_plate_invalid_target"));
                    tr.warnCooldown = 30;
                } else {
                    tr.warnCooldown--;
                }
                continue;
            }

            Tracker tr = trackers.get(id);
            if (tr == null || !plate.uid.equals(tr.uid)) {
                tr = new Tracker();
                tr.uid = plate.uid;
                trackers.put(id, tr);
            }
            if (tr.warnCooldown > 0) tr.warnCooldown--;
            if (!p.isOnGround()) {
                tr.ticks = 0;
                continue;
            }
            tr.ticks++;
            if (tr.ticks > plugin.warpPlateUseTicks) {
                TeleportService.Result r = plugin.teleport.teleport(p, target, true);
                if (r == TeleportService.Result.SUCCESS) {
                    if ("crumbling".equals(plate.shardType)) {
                        plate.shardType = null;
                        plate.shardBound = null;
                        plate.shardPlacedAt = 0L;
                        plugin.store.save();
                    }
                    trackers.remove(id);
                } else if (r == TeleportService.Result.TELEPORT_FAILED) {
                    p.sendActionBar(plugin.messages.text("warp_plate_invalid_target"));
                    tr.ticks = 0;
                } else {
                    String key = plugin.teleport.resultMessageKey(r);
                    p.sendActionBar(plugin.messages.text(key == null ? "warp_plate_invalid_target" : key));
                    tr.ticks = 0;
                }
            }
        }
        trackers.keySet().removeIf(id -> !online.contains(id));
    }
}