package com.xingyan.waystones;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockBreakEvent;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockInteractEvent;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockPlaceEvent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 方块交互、放置、破坏、物品蓄力及 GUI 事件的统一监听。 */
public class InteractionListener implements Listener {
    private final StarYanWaystonesPlugin plugin;

    public InteractionListener(StarYanWaystonesPlugin plugin) {
        this.plugin = plugin;
    }

    private static boolean isAir(ItemStack it) {
        return it == null || it.getType() == Material.AIR || it.getAmount() <= 0;
    }

    private static EquipmentSlot toBukkitHand(CustomBlockInteractEvent e) {
        try {
            if (e.hand() != null && e.hand().name().startsWith("OFF")) return EquipmentSlot.OFF_HAND;
        } catch (Throwable ignored) {
        }
        return EquipmentSlot.HAND;
    }

    // ------------------------------------------------------------------ CE 自定义方块交互

    @EventHandler(ignoreCancelled = true)
    public void onCustomBlockInteract(CustomBlockInteractEvent e) {
        if (e.action() != CustomBlockInteractEvent.Action.RIGHT_CLICK) return;
        Player p = e.player();
        Block clicked = e.bukkitBlock();
        Block lower = Util.normalizeLower(clicked);
        String id = Util.customBlockId(lower);
        WaystoneKind kind = WaystoneKind.kindOf(id);
        if (kind == null) return;

        e.setCancelled(true);
        EquipmentSlot hand = toBukkitHand(e);
        ItemStack item = e.item();
        if (isAir(item)) {
            item = hand == EquipmentSlot.OFF_HAND
                    ? p.getInventory().getItemInOffHand()
                    : p.getInventory().getItemInMainHand();
        }
        String itemId = Util.customItemId(item);

        Waystone rec = plugin.store.at(lower.getWorld().getName(), lower.getX(), lower.getY(), lower.getZ());
        if (rec == null) {
            // 兜底：为插件启用前已放置 / 外部生成的方块补建记录
            rec = makeRecord(id, lower, null, null, null);
            plugin.store.add(rec);
            plugin.store.save();
            plugin.visuals.syncActive(rec);
            plugin.visuals.refreshName(rec);
        }

        boolean sneaking = p.isSneaking();
        // 传送石碑系列方块物品的底层 material 是 paper，需按 CE 自定义物品 id 判断
        boolean holdingBlockItem = !isAir(item)
                && (item.getType().isBlock() || WaystoneKind.kindOf(itemId) != null);

        // 1) 空白卷轴：绑定到石碑类方块并转为绑定卷轴
        if ("waystones:blank_scroll".equals(itemId)) {
            if (kind == WaystoneKind.PORTSTONE) {
                p.sendActionBar(plugin.messages.text("scroll_cannot_bind_portstone"));
                p.sendMessage(plugin.messages.prefixed("scroll_cannot_bind_portstone"));
                return;
            }
            bindScroll(p, rec, hand);
            return;
        }

        // 1.5) 绑定卷轴：右键石碑直接绑定/改绑（未绑定的空白绑定卷轴也能直接绑定）
        if ("waystones:bound_scroll".equals(itemId)) {
            if (kind == WaystoneKind.PORTSTONE) {
                p.sendActionBar(plugin.messages.text("scroll_cannot_bind_portstone"));
                p.sendMessage(plugin.messages.prefixed("scroll_cannot_bind_portstone"));
                return;
            }
            bindExistingBoundScroll(p, rec, hand);
            return;
        }

        // 2) 碎片：只能对传送石盘使用
        String shardType = WaystoneKind.shardTypeOfItem(itemId);
        if (shardType != null) {
            if (kind == WaystoneKind.WARP_PLATE) {
                insertShard(p, rec, item, shardType, hand);
            } else {
                e.setCancelled(false);
            }
            return;
        }

        // 3) 蓄力物品（传送卷轴 / 返回卷轴 / 绑定卷轴 / 传送石）
        if (ItemUseManager.isChargeable(itemId)) {
            plugin.itemUse.beginUse(p, hand);
            return;
        }

        // 手持方块物品（原版方块或石碑类方块物品）时不接管交互，交给放置流程
        if (holdingBlockItem) {
            e.setCancelled(false);
            return;
        }

        if (sneaking) {
            if (kind == WaystoneKind.WARP_PLATE) {
                if (isAir(item)) ejectShard(p, rec);
                return;
            }
            if (kind == WaystoneKind.WAYSTONE) {
                plugin.gui.openEdit(p, rec);
            }
            return;
        }

        // 4) 普通（非潜行）交互
        switch (kind) {
            case WAYSTONE: {
                if (!plugin.store.isActivated(p.getUniqueId(), rec)) {
                    plugin.store.activate(p.getUniqueId(), rec.uid);
                    plugin.store.save();
                    plugin.visuals.syncActive(rec);
                    p.sendMessage(plugin.messages.prefixed("waystone_activated", plugin.store.displayNameFor(rec, p)));
                    p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.45f, 1.5f);
                } else {
                    plugin.gui.openSelection(p, GuiManager.Source.WAYSTONE, rec.uid, null);
                }
                break;
            }
            case SHARESTONE: {
                plugin.gui.openSelection(p, GuiManager.Source.SHARESTONE, rec.uid, WaystoneKind.colorOf(id));
                break;
            }
            case PORTSTONE: {
                String color = WaystoneKind.colorOf(id);
                if ("white".equals(color)) {
                    plugin.gui.openSelection(p, GuiManager.Source.PORTSTONE, rec.uid, null);
                } else {
                    plugin.gui.openSelection(p, GuiManager.Source.PORTSTONE, rec.uid, color);
                }
                break;
            }
            case WARP_PLATE: {
                sendPlateStatus(p, rec);
                break;
            }
            default:
                break;
        }
    }

    // ------------------------------------------------------------------ CE 自定义方块放置

    @EventHandler(ignoreCancelled = true)
    public void onCustomBlockPlace(CustomBlockPlaceEvent e) {
        Block placed = e.bukkitBlock();
        Block lower = Util.normalizeLower(placed);
        String id = Util.idOf(e.blockState());
        if (id == null) id = Util.customBlockId(lower);
        WaystoneKind kind = WaystoneKind.kindOf(id);
        if (kind == null) return;
        Player p = e.player();

        ItemStack used = p.getInventory().getItemInMainHand();
        String savedName = readPdcString(used, plugin.pdcName);
        String savedVis = readPdcString(used, plugin.pdcVis);
        if (savedName == null) {
            ItemStack off = p.getInventory().getItemInOffHand();
            savedName = readPdcString(off, plugin.pdcName);
            savedVis = readPdcString(off, plugin.pdcVis);
        }

        Waystone old = plugin.store.at(lower.getWorld().getName(), lower.getX(), lower.getY(), lower.getZ());
        if (old != null) {
            if (id.equals(old.typeId)) return; // 同一方块重复触发放置事件（例如双层方块的两段），忽略
            plugin.store.remove(old.uid);
        }

        Waystone rec = makeRecord(id, lower, p, savedName, savedVis);
        plugin.store.add(rec);
        if (kind == WaystoneKind.WAYSTONE) {
            // 自己用石碑物品放下来的石碑：放置人直接算已激活（放好就亮符文，能立刻用）。
            // 野生的石碑（世界里生成/别人放的）才需要先右键激活一次。
            plugin.store.activate(p.getUniqueId(), rec.uid);
        }
        plugin.store.save();
        plugin.visuals.syncActive(rec);
        plugin.visuals.refreshName(rec);
    }

    private Waystone makeRecord(String id, Block lower, Player owner, String savedName, String savedVis) {
        Waystone w = new Waystone();
        w.uid = UUID.randomUUID().toString();
        w.typeId = id;
        w.world = lower.getWorld().getName();
        w.x = lower.getX();
        w.y = lower.getY();
        w.z = lower.getZ();
        w.name = savedName;
        w.owner = owner == null ? null : owner.getUniqueId().toString();
        if (savedVis != null && (savedVis.equals("ACTIVATION") || savedVis.equals("GLOBAL") || savedVis.equals("SHARD_ONLY"))) {
            w.visibility = savedVis;
        } else {
            w.visibility = "ACTIVATION";
        }
        w.createdAt = System.currentTimeMillis();
        if (WaystoneKind.kindOf(id) == WaystoneKind.WARP_PLATE) {
            w.shardType = "dormant";
            w.shardBound = null;
            w.shardPlacedAt = System.currentTimeMillis();
        }
        return w;
    }

    // ------------------------------------------------------------------ CE 自定义方块破坏

    @EventHandler(ignoreCancelled = true)
    public void onCustomBlockBreak(CustomBlockBreakEvent e) {
        String id = Util.idOf(e.blockState());
        Block bukkit = e.bukkitBlock();
        if (id == null) id = Util.customBlockId(bukkit);
        WaystoneKind kind = WaystoneKind.kindOf(id);
        if (kind == null) return;

        String half = Util.stateValue(e.blockState(), "half");
        Block lower = "upper".equals(half) ? bukkit.getRelative(BlockFace.DOWN) : bukkit;
        World world = lower.getWorld();
        Waystone rec = plugin.store.at(world.getName(), lower.getX(), lower.getY(), lower.getZ());
        if (rec == null) {
            rec = plugin.store.at(bukkit.getWorld().getName(), bukkit.getX(), bukkit.getY(), bukkit.getZ());
            if (rec == null) rec = plugin.store.at(bukkit.getWorld().getName(), bukkit.getX(), bukkit.getY() - 1, bukkit.getZ());
        }
        if (rec == null) return;

        e.setDropItems(false);
        Player p = e.getPlayer();
        ItemStack tool = p == null ? null : p.getInventory().getItemInMainHand();
        boolean correctTool = tool != null && tool.getType().name().endsWith("_PICKAXE");
        boolean creative = p != null && p.getGameMode() == GameMode.CREATIVE;
        boolean canDrop = !creative && correctTool;
        boolean silk = correctTool && tool.getEnchantmentLevel(Enchantment.SILK_TOUCH) > 0;

        Location dropLoc = lower.getLocation().add(0.5, 0.5, 0.5);
        if (canDrop) {
            if (kind != WaystoneKind.WARP_PLATE) {
                ItemStack drop = Util.buildItem(rec.typeId, 1);
                if (drop != null) {
                    if (silk) applyPreserveTags(drop, rec);
                    world.dropItemNaturally(dropLoc, drop);
                }
            } else {
                ItemStack plate = Util.buildItem(rec.typeId, 1);
                if (plate != null) world.dropItemNaturally(dropLoc, plate);
                if (rec.plateLocked || "deepslate".equals(rec.shardType)) {
                    ItemStack lock = plugin.itemUse.buildShardItem("deepslate", null);
                    if (lock != null) world.dropItemNaturally(dropLoc, lock);
                } else if (rec.shardType != null) {
                    String bound = ("attuned".equals(rec.shardType) || "crumbling".equals(rec.shardType)) ? rec.shardBound : null;
                    ItemStack shard = plugin.itemUse.buildShardItem(rec.shardType, bound);
                    if (shard != null) world.dropItemNaturally(dropLoc, shard);
                }
            }
        }

        plugin.visuals.removeDisplay(rec);
        plugin.store.remove(rec.uid);
        // 源石盘被拆：绑定了它的其他石盘里的共鸣碎片碎裂失效（仍可潜行右键取出，但不再能传送）
        if (kind == WaystoneKind.WARP_PLATE) {
            for (Waystone other : plugin.store.all()) {
                if (other.isWarpPlate() && rec.uid.equals(other.shardBound)
                        && "attuned".equals(other.shardType)) {
                    other.shardType = "crumbling";
                }
            }
        }
        plugin.store.save();
    }

    private void applyPreserveTags(ItemStack item, Waystone rec) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        if (rec.name != null && !rec.name.isEmpty()) {
            meta.getPersistentDataContainer().set(plugin.pdcName, PersistentDataType.STRING, rec.name);
        }
        if (rec.visibility != null && !"ACTIVATION".equals(rec.visibility)) {
            meta.getPersistentDataContainer().set(plugin.pdcVis, PersistentDataType.STRING, rec.visibility);
        }
        item.setItemMeta(meta);
    }

    // ------------------------------------------------------------------ 卷轴绑定

    private void bindScroll(Player p, Waystone rec, EquipmentSlot hand) {
        // 先生成新卷轴，再扣空白卷轴，避免物品缺失/异常时吞掉玩家物品
        ItemStack bound = Util.buildItem("waystones:bound_scroll", 1);
        if (bound == null) {
            p.sendMessage(plugin.messages.prefixed("item_missing"));
            return;
        }
        boolean consumed = plugin.itemUse.consumeFromHand(p, hand, "waystones:blank_scroll");
        if (!consumed) {
            consumed = plugin.itemUse.consumeFromHand(p,
                    hand == EquipmentSlot.OFF_HAND ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND,
                    "waystones:blank_scroll");
        }
        if (!consumed) consumed = plugin.itemUse.consumeOneAnywhere(p, "waystones:blank_scroll");
        if (!consumed) return;

        writeBoundScroll(p, bound, rec);
        Map<Integer, ItemStack> left = p.getInventory().addItem(bound);
        for (ItemStack rest : left.values()) p.getWorld().dropItemNaturally(p.getLocation(), rest);
        p.sendMessage(plugin.messages.prefixed("scroll_bound", plugin.store.displayNameFor(rec, p)));
        p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 1.0f);
    }

    /** 已存在的绑定卷轴（含直接给予、尚未绑定的绑定卷轴）：右键石碑直接写入/更新绑定目标。 */
    private void bindExistingBoundScroll(Player p, Waystone rec, EquipmentSlot hand) {
        int slot = findHeldSlot(p, hand, "waystones:bound_scroll");
        if (slot < 0) return;
        ItemStack item = p.getInventory().getItem(slot);
        if (item == null || item.getType().isAir()) return;
        writeBoundScroll(p, item, rec);
        p.getInventory().setItem(slot, item);
        p.sendMessage(plugin.messages.prefixed("scroll_bound", plugin.store.displayNameFor(rec, p)));
        p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 1.0f);
        p.updateInventory();
    }

    private int findHeldSlot(Player p, EquipmentSlot hand, String itemId) {
        if (hand == EquipmentSlot.OFF_HAND && itemId.equals(Util.customItemId(p.getInventory().getItemInOffHand()))) return 40;
        ItemStack main = p.getInventory().getItemInMainHand();
        if (itemId.equals(Util.customItemId(main))) return p.getInventory().getHeldItemSlot();
        if (hand != EquipmentSlot.OFF_HAND && itemId.equals(Util.customItemId(p.getInventory().getItemInOffHand()))) return 40;
        if (itemId.equals(Util.customItemId(p.getInventory().getItemInMainHand()))) return p.getInventory().getHeldItemSlot();
        return -1;
    }

    private void writeBoundScroll(Player p, ItemStack item, Waystone rec) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        meta.getPersistentDataContainer().set(plugin.pdcBound, PersistentDataType.STRING, rec.uid);
        List<String> lore = Util.loreOf(meta);
        // 改绑时移除旧的“绑定到：xxx”行，保留其他自定义 lore
        lore.removeIf(line -> {
            String plain = ChatColor.stripColor(Util.legacy(line == null ? "" : line));
            return plain != null && plain.contains("绑定到：");
        });
        lore.add(Util.legacy(plugin.messages.raw("bound_lore", plugin.store.displayNameFor(rec, p))));
        meta.setLore(lore);
        item.setItemMeta(meta);
    }

    // ------------------------------------------------------------------ 传送石盘碎片

    private void insertShard(Player p, Waystone rec, ItemStack item, String shardType, EquipmentSlot hand) {
        if (!rec.isWarpPlate()) return;
        if (rec.plateLocked) {
            p.sendActionBar(plugin.messages.text("warp_plate_locked"));
            return;
        }
        if (rec.shardType != null) {
            p.sendActionBar(plugin.messages.text("warp_plate_occupied"));
            return;
        }
        // 深板岩碎片：封口，使该石盘只作为传送落点（像 Landing Plate）
        if ("deepslate".equals(shardType)) {
            String itemId = WaystoneKind.shardItemId(shardType);
            if (!plugin.itemUse.consumeFromHand(p, hand, itemId)
                    && !plugin.itemUse.consumeOneAnywhere(p, itemId)) return;
            rec.plateLocked = true;
            rec.shardType = null;
            rec.shardBound = null;
            rec.shardPlacedAt = 0L;
            plugin.store.save();
            p.playSound(p.getLocation(), Sound.BLOCK_DEEPSLATE_PLACE, 0.8f, 1.0f);
            p.sendActionBar(plugin.messages.text("warp_plate_deepslate_inserted"));
            return;
        }
        // 沉眠碎片：放入后短暂共鸣，随后弹出一块绑定本石盘的共鸣碎片（石盘恢复为空）
        if ("dormant".equals(shardType)) {
            String itemId = WaystoneKind.shardItemId(shardType);
            if (!plugin.itemUse.consumeFromHand(p, hand, itemId)
                    && !plugin.itemUse.consumeOneAnywhere(p, itemId)) return;
            rec.shardType = "dormant";
            rec.shardBound = null;
            rec.shardPlacedAt = System.currentTimeMillis();
            plugin.store.save();
            p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.0f);
            p.sendActionBar(plugin.messages.text("warp_plate_inserted", plateStatusText(rec)));
            return;
        }
        // 共鸣碎片 / 破碎的共鸣碎片：放入另一块石盘，站上此石盘即可传送到碎片绑定的源石盘
        String bound = null;
        if ("attuned".equals(shardType) || "crumbling".equals(shardType)) {
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                bound = meta.getPersistentDataContainer().get(plugin.pdcBound, PersistentDataType.STRING);
            }
            if (bound == null || bound.isBlank()) {
                p.sendActionBar(plugin.messages.text("warp_plate_shard_unbound"));
                return;
            }
            if (bound.equals(rec.uid)) {
                p.sendActionBar(plugin.messages.text("warp_plate_self_bound"));
                return;
            }
            Waystone target = plugin.store.byUid(bound);
            if (target == null || !target.isWarpPlate()) {
                p.sendActionBar(plugin.messages.text("warp_plate_target_missing"));
                return;
            }
        }
        String itemId = WaystoneKind.shardItemId(shardType);
        if (itemId == null) return;
        if (!plugin.itemUse.consumeFromHand(p, hand, itemId)) {
            if (!plugin.itemUse.consumeOneAnywhere(p, itemId)) return;
        }
        rec.shardType = shardType;
        rec.shardBound = bound;
        rec.shardPlacedAt = System.currentTimeMillis();
        plugin.store.save();
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.0f);
        p.sendActionBar(plugin.messages.text("warp_plate_inserted", plateStatusText(rec)));
    }

    private void ejectShard(Player p, Waystone rec) {
        if (rec == null || !rec.isWarpPlate()) return;
        if (rec.plateLocked) {
            p.sendActionBar(plugin.messages.text("warp_plate_locked"));
            return;
        }
        if (rec.shardType == null) {
            p.sendActionBar(plugin.messages.text("warp_plate_empty"));
            return;
        }
        String st = rec.shardType;
        String bound = ("attuned".equals(st) || "crumbling".equals(st)) ? rec.shardBound : null;
        ItemStack shard = plugin.itemUse.buildShardItem(st, bound);
        rec.shardType = null;
        rec.shardBound = null;
        rec.shardPlacedAt = 0L;
        plugin.store.save();
        if (shard != null) {
            World w = rec.bukkitWorld();
            Location loc = rec.plateStand();
            if (w != null) w.dropItemNaturally(loc == null ? p.getLocation() : loc, shard);
        }
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 0.8f);
        p.sendActionBar(plugin.messages.text("warp_plate_ejected"));
    }

    private String plateTargetLabel(Waystone target) {
        if (target == null) return "未知";
        return target.displayName() + " (" + target.x + ", " + target.y + ", " + target.z + ")";
    }

    public String plateStatusText(Waystone rec) {
        if (rec == null) return plugin.messages.raw("shard_empty");
        if (rec.plateLocked || "deepslate".equals(rec.shardType)) return plugin.messages.raw("shard_filled");
        if (rec.shardType == null) return plugin.messages.raw("shard_empty");
        switch (rec.shardType) {
            case "dormant":
                return plugin.messages.raw("shard_dormant");
            case "attuned":
            case "crumbling": {
                Waystone target = plugin.store.byUid(rec.shardBound);
                if (target == null || !target.isWarpPlate()) return plugin.messages.raw("shard_attuned_dead");
                String key = "attuned".equals(rec.shardType) ? "shard_attuned" : "shard_crumbling";
                return plugin.messages.raw(key, plateTargetLabel(target));
            }
            default:
                return plugin.messages.raw("shard_empty");
        }
    }

    private void sendPlateStatus(Player p, Waystone rec) {
        p.sendActionBar(plugin.messages.text("plate_status", plateStatusText(rec)));
    }

    // ------------------------------------------------------------------ 普通物品右键（空气 / 原版方块）

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent e) {
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) return;
        Block clicked = e.getClickedBlock();
        if (a == Action.RIGHT_CLICK_BLOCK && clicked != null && Util.customBlockId(clicked) != null) {
            return; // CE 自定义方块已由 CustomBlockInteractEvent 处理
        }
        ItemStack item = e.getItem();
        String id = Util.customItemId(item);
        if (id == null) return;
        if (ItemUseManager.isChargeable(id)) {
            if (plugin.itemUse.beginUse(e.getPlayer(), e.getHand())) {
                e.setCancelled(true);
            }
        }
    }

    // ------------------------------------------------------------------ 蓄力打断

    @EventHandler
    public void onItemHeld(PlayerItemHeldEvent e) {
        plugin.itemUse.cancel(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent e) {
        plugin.itemUse.cancel(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p) plugin.itemUse.cancel(p.getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.itemUse.cancel(e.getPlayer().getUniqueId());
        plugin.gui.pendingRenames.remove(e.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ 聊天重命名

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAsyncChat(AsyncChatEvent e) {
        Player p = e.getPlayer();
        GuiManager.PendingRename pr = plugin.gui.pendingRenames.get(p.getUniqueId());
        if (pr == null) return;
        e.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(e.message());
        Bukkit.getScheduler().runTask(plugin, () -> {
            plugin.gui.pendingRenames.remove(p.getUniqueId(), pr);
            plugin.gui.completeRename(p, pr, text);
        });
    }

    // ------------------------------------------------------------------ 工具

    private String readPdcString(ItemStack item, org.bukkit.NamespacedKey key) {
        if (isAir(item)) return null;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return null;
        return meta.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }
}