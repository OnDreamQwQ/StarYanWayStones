package com.xingyan.waystones;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitRunnable;

/**
 * 已激活的传送石碑周围飘一点点“附魔台”符文粒子（原版附魔台书页上面那种小字）。
 * 数量刻意压得很少，只做氛围，不糊屏幕。
 */
public class WaystoneParticles extends BukkitRunnable {

    private final StarYanWaystonesPlugin plugin;
    private boolean enchantSupported = true;

    public WaystoneParticles(StarYanWaystonesPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        for (Waystone w : plugin.store.all()) {
            if (w.kind() != WaystoneKind.WAYSTONE) continue;
            if (!w.isNormalWaystone()) continue;
            if (!plugin.store.anyActivated(w.uid)) continue;   // 没激活过的石碑不放粒子
            Location c = w.center();
            if (c == null) continue;
            World world = c.getWorld();
            if (world == null) continue;
            if (!world.isChunkLoaded(c.getBlockX() >> 4, c.getBlockZ() >> 4)) continue;

            double px = c.getX();
            double py = c.getY() + 1.15;
            double pz = c.getZ();
            if (enchantSupported) {
                try {
                    world.spawnParticle(Particle.ENCHANT, px, py, pz, 2, 0.55, 0.55, 0.55, 0.0);
                    continue;
                } catch (Throwable t) {
                    enchantSupported = false;   // 该服务端不支持带零数据的 enchant 粒子时退化成女巫粒子
                }
            }
            world.spawnParticle(Particle.WITCH, px, py, pz, 2, 0.55, 0.6, 0.55, 0.0);
        }
    }
}
