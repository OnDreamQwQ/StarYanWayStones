package com.xingyan.waystones;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 卷轴 / 传送石的右键蓄力与消耗处理。 */
public class ItemUseManager {
    private static class Charge {
        String itemId;
        EquipmentSlot hand;
        int remaining;
        BukkitTask task;

        Charge(String itemId, EquipmentSlot hand, int ticks) {
            this.itemId = itemId;
            this.hand = hand;
            this.remaining = ticks;
        }
    }

    private final StarYanWaystonesPlugin plugin;
    private final Map<UUID, Charge> charging = new HashMap<>();

    public ItemUseManager(StarYanWaystonesPlugin plugin) {
        this.plugin = plugin;
    }

    public static boolean isChargeable(String id) {
        if (id == null) return false;
        switch (id) {
            case "waystones:warp_scroll":
            case "waystones:bound_scroll":
            case "waystones:return_scroll":
            case "waystones:warp_stone":
                return true;
            default:
                return false;
        }
    }

    public boolean isCharging(UUID uuid) {
        return charging.containsKey(uuid);
    }

    /** @return true 表示该物品需要蓄力使用（已开始蓄力或正在蓄力） */
    public boolean beginUse(Player player, EquipmentSlot hand) {
        if (hand == null) hand = EquipmentSlot.HAND;
        ItemStack held = hand == EquipmentSlot.OFF_HAND
                ? player.getInventory().getItemInOffHand()
                : player.getInventory().getItemInMainHand();
        String id = Util.customItemId(held);
        if (!isChargeable(id)) return false;
        if ("waystones:bound_scroll".equals(id) && getBoundUid(held) == null) {
            player.sendMessage(plugin.messages.prefixed("scroll_not_yet_bound"));
            return true;
        }
        if (charging.containsKey(player.getUniqueId())) return true;

        int ticks = "waystones:warp_stone".equals(id) ? plugin.warpStoneUseTicks : plugin.scrollUseTicks;
        if (ticks < 1) ticks = 1;
        Charge c = new Charge(id, hand, ticks);
        player.playSound(player.getLocation(), Sound.BLOCK_PORTAL_TRIGGER, 0.2f, 2.0f);
        c.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(player, c), 1L, 1L);
        charging.put(player.getUniqueId(), c);
        return true;
    }

    private void tick(Player player, Charge c) {
        if (!player.isOnline()) {
            stop(c);
            charging.remove(player.getUniqueId(), c);
            return;
        }
        if (charging.get(player.getUniqueId()) != c) {
            stop(c);
            return;
        }
        ItemStack held = currentHand(player, c.hand);
        if (!c.itemId.equals(Util.customItemId(held))) {
            cancel(player.getUniqueId());
            return;
        }
        c.remaining--;
        Location loc = player.getEyeLocation().add(player.getEyeLocation().getDirection().multiply(0.6)).add(0, -0.25, 0);
        player.getWorld().spawnParticle(Particle.REVERSE_PORTAL, loc, 2, 0.08, 0.08, 0.08, 0.01);
        if (c.remaining <= 0) {
            stop(c);
            charging.remove(player.getUniqueId(), c);
            finishUse(player, c);
        }
    }

    public void cancel(UUID uuid) {
        Charge c = charging.remove(uuid);
        if (c != null) stop(c);
    }

    private void stop(Charge c) {
        if (c.task != null) {
            try {
                c.task.cancel();
            } catch (Throwable ignored) {
            }
            c.task = null;
        }
    }

    private ItemStack currentHand(Player player, EquipmentSlot hand) {
        return hand == EquipmentSlot.OFF_HAND
                ? player.getInventory().getItemInOffHand()
                : player.getInventory().getItemInMainHand();
    }

    private void finishUse(Player player, Charge c) {
        switch (c.itemId) {
            case "waystones:warp_scroll":
                plugin.gui.openSelection(player, GuiManager.Source.WARP_SCROLL, null, null);
                break;
            case "waystones:warp_stone":
                plugin.gui.openSelection(player, GuiManager.Source.WARP_STONE, null, null);
                break;
            case "waystones:bound_scroll": {
                ItemStack held = currentHand(player, c.hand);
                String bound = getBoundUid(held);
                if (bound == null) {
                    player.sendMessage(plugin.messages.prefixed("scroll_not_yet_bound"));
                    return;
                }
                Waystone target = plugin.store.byUid(bound);
                if (target == null || target.kind() == WaystoneKind.PORTSTONE || !plugin.teleport.isIntact(target)) {
                    player.sendMessage(plugin.messages.prefixed("waystone_missing"));
                    return;
                }
                int cost = plugin.teleport.computeXpCost(player, target, false);
                TeleportService.Result r = plugin.teleport.teleport(player, target, false);
                if (r == TeleportService.Result.SUCCESS) {
                    consumeFromHand(player, c.hand, c.itemId);
                    player.sendMessage(plugin.messages.prefixed("teleported", plugin.store.displayNameFor(target, player)));
                } else {
                    sendResult(player, r, cost);
                }
                break;
            }
            case "waystones:return_scroll": {
                Waystone target = plugin.teleport.nearestWaystone(player);
                if (target == null) {
                    player.sendMessage(plugin.messages.prefixed("return_none"));
                    return;
                }
                int cost = plugin.teleport.computeXpCost(player, target, false);
                TeleportService.Result r = plugin.teleport.teleport(player, target, false);
                if (r == TeleportService.Result.SUCCESS) {
                    consumeFromHand(player, c.hand, c.itemId);
                    player.sendMessage(plugin.messages.prefixed("teleported", plugin.store.displayNameFor(target, player)));
                } else {
                    sendResult(player, r, cost);
                }
                break;
            }
            default:
                break;
        }
    }

    public void sendResult(Player player, TeleportService.Result r, int cost) {
        if (r == TeleportService.Result.SUCCESS) return;
        if (r == TeleportService.Result.NOT_ENOUGH_XP) {
            player.sendMessage(plugin.messages.prefixed("not_enough_xp", cost));
            return;
        }
        String key = plugin.teleport.resultMessageKey(r);
        if (key != null) player.sendMessage(plugin.messages.prefixed(key));
    }

    public String getBoundUid(ItemStack item) {
        if (item == null || item.getType().isAir()) return null;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return null;
        return meta.getPersistentDataContainer().get(plugin.pdcBound, PersistentDataType.STRING);
    }

    /** 消耗指定手的 1 个匹配物品。 */
    public boolean consumeFromHand(Player player, EquipmentSlot hand, String expectId) {
        PlayerInventory inv = player.getInventory();
        if (hand == EquipmentSlot.OFF_HAND) {
            ItemStack it = inv.getItemInOffHand();
            if (expectId.equals(Util.customItemId(it))) {
                if (it.getAmount() <= 1) inv.setItemInOffHand(null);
                else {
                    it.setAmount(it.getAmount() - 1);
                    inv.setItemInOffHand(it);
                }
                return true;
            }
            return false;
        }
        ItemStack it = inv.getItemInMainHand();
        if (!expectId.equals(Util.customItemId(it))) return false;
        if (it.getAmount() <= 1) inv.setItemInMainHand(null);
        else {
            it.setAmount(it.getAmount() - 1);
            inv.setItemInMainHand(it);
        }
        return true;
    }

    /** 从主手或背包里找到并消耗 1 个指定 CE 物品。 */
    public boolean consumeOneAnywhere(Player player, String itemId) {
        PlayerInventory inv = player.getInventory();
        ItemStack main = inv.getItemInMainHand();
        if (itemId.equals(Util.customItemId(main))) {
            if (main.getAmount() <= 1) inv.setItemInMainHand(null);
            else {
                main.setAmount(main.getAmount() - 1);
                inv.setItemInMainHand(main);
            }
            return true;
        }
        ItemStack off = inv.getItemInOffHand();
        if (itemId.equals(Util.customItemId(off))) {
            if (off.getAmount() <= 1) inv.setItemInOffHand(null);
            else {
                off.setAmount(off.getAmount() - 1);
                inv.setItemInOffHand(off);
            }
            return true;
        }
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack it = contents[i];
            if (it == null || it.getType().isAir()) continue;
            if (itemId.equals(Util.customItemId(it))) {
                if (it.getAmount() <= 1) inv.setItem(i, null);
                else {
                    it.setAmount(it.getAmount() - 1);
                    inv.setItem(i, it);
                }
                return true;
            }
        }
        return false;
    }

    private int findWarpStoneSlot(Player player) {
        PlayerInventory inv = player.getInventory();
        if ("waystones:warp_stone".equals(Util.customItemId(inv.getItem(inv.getHeldItemSlot())))) {
            return inv.getHeldItemSlot();
        }
        if ("waystones:warp_stone".equals(Util.customItemId(inv.getItemInOffHand()))) return 40;
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length; i++) {
            if ("waystones:warp_stone".equals(Util.customItemId(contents[i]))) return i;
        }
        return -1;
    }

    /** 传送石传送成功后消耗耐久（默认 80 / 10000，耗尽即碎）。 */
    public void damageWarpStone(Player player) {
        if (!plugin.durabilityCostEnabled) return;
        PlayerInventory inv = player.getInventory();
        int slot = findWarpStoneSlot(player);
        if (slot < 0) return;
        ItemStack item = inv.getItem(slot);
        if (item == null || item.getType().isAir()) return;
        int cost = Math.max(0, plugin.warpStoneDurabilityCost);

        int max = 10000;
        int damage = 0;
        boolean viaMeta = false;
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof Damageable d) {
            viaMeta = true;
            if (d.hasMaxDamage()) max = d.getMaxDamage();
            damage = d.getDamage();
        }
        if (viaMeta) {
            int nd = damage + cost;
            if (nd >= max) {
                inv.setItem(slot, null);
                player.sendMessage(plugin.messages.prefixed("warp_stone_broken"));
                return;
            }
            ((Damageable) meta).setDamage(nd);
            item.setItemMeta(meta);
            inv.setItem(slot, item);
        } else {
            meta = item.getItemMeta();
            if (meta == null) return;
            Integer used = meta.getPersistentDataContainer().get(plugin.pdcDura, PersistentDataType.INTEGER);
            int nu = (used == null ? 0 : used) + cost;
            if (nu >= max) {
                inv.setItem(slot, null);
                player.sendMessage(plugin.messages.prefixed("warp_stone_broken"));
                return;
            }
            meta.getPersistentDataContainer().set(plugin.pdcDura, PersistentDataType.INTEGER, nu);
            item.setItemMeta(meta);
            inv.setItem(slot, item);
        }
    }

    /** 生成带绑定信息的碎片物品。 */
    public ItemStack buildShardItem(String shardType, String boundUid) {
        String id = WaystoneKind.shardItemId(shardType);
        if (id == null) return null;
        ItemStack item = Util.buildItem(id, 1);
        if (item == null) return null;
        if (boundUid != null) {
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.getPersistentDataContainer().set(plugin.pdcBound, PersistentDataType.STRING, boundUid);
                Waystone target = plugin.store.byUid(boundUid);
                String targetName = target != null ? target.displayName() : "未知";
                List<String> lore = Util.loreOf(meta);
                lore.add(Util.legacy("&7绑定到：&f" + targetName));
                meta.setLore(lore);
                item.setItemMeta(meta);
            }
        }
        return item;
    }
}