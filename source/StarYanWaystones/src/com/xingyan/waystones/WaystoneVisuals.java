package com.xingyan.waystones;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 传送石碑的世界内表现：
 * 1) 石碑本体由 CraftEngine 自定义方块本身渲染（原始 bottom/top 模型 + 去 cullface + 不可遮挡设置），
 *    不再用 ItemDisplay 复刻模型，避免黑模与隐形方块造成的透视；
 * 2) 石碑上方悬浮显示传送点名称（TextDisplay，持久化并按 chunk 自动恢复/清理）；
 * 3) 旧版激活符文 BlockDisplay 与 1.0.1 的 ItemDisplay 展示模型会在启动/区块加载时自动清理。
 */
public class WaystoneVisuals implements Listener {
    private static final String NS = "waystones";

    private final StarYanWaystonesPlugin plugin;
    private BukkitTask readyTask;
    private int readyAttempts;

    public WaystoneVisuals(StarYanWaystonesPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ 区块加载恢复

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent e) {
        if (!isCeReady()) {
            scheduleReadyRetry();
            return; // 等 CE 异步加载完方块后再处理，避免误删已保存的显示实体
        }
        Chunk chunk = e.getChunk();
        World world = chunk.getWorld();
        cleanupLegacyEntitiesInChunk(chunk);
        Map<String, List<TextDisplay>> textDisplays = new HashMap<>();
        for (Entity entity : chunk.getEntities()) {
            if (entity instanceof TextDisplay td) {
                String uid = td.getPersistentDataContainer().get(plugin.pdcDisplay, PersistentDataType.STRING);
                if (uid != null) textDisplays.computeIfAbsent(uid, k -> new ArrayList<>()).add(td);
            }
        }
        Set<String> kept = new HashSet<>();
        for (Waystone w : new ArrayList<>(plugin.store.all())) {
            if (w.kind() != WaystoneKind.WAYSTONE) continue;
            if (w.world == null || !w.world.equals(world.getName())) continue;
            if ((w.x >> 4) != chunk.getX() || (w.z >> 4) != chunk.getZ()) continue;
            if (!isBlockIntact(w, world)) continue;
            kept.add(w.uid);
            updateOrSpawnText(world, w, textDisplays.get(w.uid));
        }
        for (Map.Entry<String, List<TextDisplay>> entry : textDisplays.entrySet()) {
            if (kept.contains(entry.getKey())) continue;
            for (TextDisplay td : entry.getValue()) td.remove();
        }
    }

    public void refreshAll() {
        if (!isCeReady()) {
            scheduleReadyRetry();
            return;
        }
        cancelReadyTask();
        cleanupLegacyDisplays();
        for (Waystone w : new ArrayList<>(plugin.store.all())) {
            if (w.kind() != WaystoneKind.WAYSTONE) continue;
            refreshName(w);
        }
    }

    /** 清理旧版激活符文 BlockDisplay 与 1.0.1 的 ItemDisplay 展示模型。 */
    private void cleanupLegacyDisplays() {
        for (World world : plugin.getServer().getWorlds()) {
            for (Entity entity : world.getEntities()) {
                removeIfLegacyDisplay(entity);
            }
        }
    }

    private void cleanupLegacyEntitiesInChunk(Chunk chunk) {
        for (Entity entity : chunk.getEntities()) {
            removeIfLegacyDisplay(entity);
        }
    }

    private void removeIfLegacyDisplay(Entity entity) {
        if (entity instanceof BlockDisplay bd
                && bd.getPersistentDataContainer().has(plugin.pdcOverlay, PersistentDataType.STRING)) {
            bd.remove();
        } else if (entity instanceof ItemDisplay id
                && id.getPersistentDataContainer().has(plugin.pdcModel, PersistentDataType.STRING)) {
            id.remove();
        }
    }

    // ------------------------------------------------------------------ 悬浮名称

    public void refreshName(Waystone w) {
        if (w == null || w.kind() != WaystoneKind.WAYSTONE) return;
        if (!isCeReady()) {
            scheduleReadyRetry();
            return;
        }
        World world = w.bukkitWorld();
        if (world == null) return;
        if (!world.isChunkLoaded(w.x >> 4, w.z >> 4)) return;
        List<TextDisplay> existingText = findTextDisplays(world, w.uid);
        if (!isBlockIntact(w, world)) {
            for (TextDisplay td : existingText) td.remove();
            removeLegacyFor(world, w.uid);
            return;
        }
        updateOrSpawnText(world, w, existingText);
        removeLegacyFor(world, w.uid);
    }

    public void removeDisplay(Waystone w) {
        if (w == null || w.kind() != WaystoneKind.WAYSTONE) return;
        World world = w.bukkitWorld();
        if (world == null) return;
        if (!world.isChunkLoaded(w.x >> 4, w.z >> 4)) return;
        for (TextDisplay td : findTextDisplays(world, w.uid)) td.remove();
        removeLegacyFor(world, w.uid);
    }

    private void removeLegacyFor(World world, String uid) {
        for (ItemDisplay id : findModelDisplays(world, uid)) id.remove();
        for (BlockDisplay bd : findOverlays(world, uid)) bd.remove();
    }

    private List<TextDisplay> findTextDisplays(World world, String uid) {
        List<TextDisplay> out = new ArrayList<>();
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof TextDisplay td)) continue;
            String tag = td.getPersistentDataContainer().get(plugin.pdcDisplay, PersistentDataType.STRING);
            if (uid.equals(tag)) out.add(td);
        }
        return out;
    }

    private List<ItemDisplay> findModelDisplays(World world, String uid) {
        List<ItemDisplay> out = new ArrayList<>();
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof ItemDisplay id)) continue;
            String tag = id.getPersistentDataContainer().get(plugin.pdcModel, PersistentDataType.STRING);
            if (uid.equals(tag)) out.add(id);
        }
        return out;
    }

    private List<BlockDisplay> findOverlays(World world, String uid) {
        List<BlockDisplay> out = new ArrayList<>();
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof BlockDisplay bd)) continue;
            String tag = bd.getPersistentDataContainer().get(plugin.pdcOverlay, PersistentDataType.STRING);
            if (uid.equals(tag)) out.add(bd);
        }
        return out;
    }

    private void updateOrSpawnText(World world, Waystone w, List<TextDisplay> existing) {
        Location loc = new Location(world, w.x + 0.5, w.y + 2.35, w.z + 0.5);
        TextDisplay td;
        if (existing != null && !existing.isEmpty()) {
            td = existing.get(0);
            for (int i = 1; i < existing.size(); i++) existing.get(i).remove();
            if (td.getLocation().distanceSquared(loc) > 0.01) td.teleport(loc);
        } else {
            td = world.spawn(loc, TextDisplay.class, display -> {
                display.getPersistentDataContainer().set(plugin.pdcDisplay, PersistentDataType.STRING, w.uid);
                applyDisplaySettings(display);
            });
        }
        td.text(Component.text(w.displayName(), NamedTextColor.GOLD));
    }

    private void applyDisplaySettings(TextDisplay td) {
        td.setPersistent(true);
        td.setBillboard(Display.Billboard.CENTER);
        td.setAlignment(TextDisplay.TextAlignment.CENTER);
        td.setSeeThrough(false);
        td.setShadowed(true);
        td.setDefaultBackground(false);
        td.setLineWidth(300);
    }

    private boolean isBlockIntact(Waystone w, World world) {
        Block lower = world.getBlockAt(w.x, w.y, w.z);
        String id = Util.customBlockId(lower);
        return w.typeId != null && w.typeId.equals(id);
    }

    // ------------------------------------------------------------------ 兼容旧调用（激活符文已移除）

    public boolean isEverActivated(Waystone w) {
        if (w == null) return false;
        if (w.owner != null && !w.owner.isEmpty()) return true;
        if (w.isGlobal()) return true;
        return plugin.store.anyActivated(w.uid);
    }

    /** 旧版同步激活符文入口，现仅确保石碑悬浮名称存在并清掉旧展示实体。 */
    public void syncActive(Waystone w) {
        if (w == null || w.kind() != WaystoneKind.WAYSTONE) return;
        World world = w.bukkitWorld();
        if (world == null || !world.isChunkLoaded(w.x >> 4, w.z >> 4)) return;
        if (!isCeReady()) {
            scheduleReadyRetry();
            return;
        }
        removeLegacyFor(world, w.uid);
        refreshName(w);
    }

    // ------------------------------------------------------------------ CE 异步加载重试

    private boolean isCeReady() {
        try {
            BlockDefinition main = CraftEngineBlocks.byId(Key.of(NS, "waystone"));
            return main != null;
        } catch (Throwable t) {
            return false;
        }
    }

    private void scheduleReadyRetry() {
        if (readyTask != null) return;
        readyAttempts = 0;
        readyTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (isCeReady()) {
                cancelReadyTask();
                refreshAll();
                return;
            }
            if (++readyAttempts >= 300) {
                cancelReadyTask();
                plugin.getLogger().warning("等待 CraftEngine 方块加载超时，传送石碑悬浮名称暂未刷新。");
            }
        }, 10L, 20L);
    }

    private void cancelReadyTask() {
        if (readyTask != null) {
            try {
                readyTask.cancel();
            } catch (Throwable ignored) {
            }
            readyTask = null;
        }
    }
}