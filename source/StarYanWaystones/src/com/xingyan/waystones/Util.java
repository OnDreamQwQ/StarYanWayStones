package com.xingyan.waystones;

import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.bukkit.item.BukkitItemDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/** 通用工具：CraftEngine 自定义方块/物品读写、颜色文本处理。 */
public final class Util {
    private Util() {}

    public static String legacy(String s) {
        return s == null ? "" : ChatColor.translateAlternateColorCodes('&', s);
    }

    public static String plain(String s) {
        return s == null ? "" : ChatColor.stripColor(legacy(s));
    }

    public static String idOf(ImmutableBlockState state) {
        if (state == null) return null;
        try {
            Key k = state.owner().value().id();
            return k.namespace() + ":" + k.value();
        } catch (Throwable t) {
            return null;
        }
    }

    public static ImmutableBlockState state(Block block) {
        if (block == null) return null;
        try {
            if (!CraftEngineBlocks.isCustomBlock(block)) return null;
            return CraftEngineBlocks.getCustomBlockState(block);
        } catch (Throwable t) {
            return null;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static String stateValue(ImmutableBlockState state, String propName) {
        if (state == null) return null;
        try {
            Property raw = state.getProperty(propName);
            if (raw == null) return null;
            Comparable v = state.get(raw);
            if (v == null) return null;
            return raw.valueName(v);
        } catch (Throwable t) {
            return null;
        }
    }

    public static String customBlockId(Block block) {
        return idOf(state(block));
    }

    /** 双层方块（下半在下方一格）归一到下半方块；单格方块原样返回。 */
    public static Block normalizeLower(Block block) {
        if (block == null) return null;
        ImmutableBlockState s = state(block);
        if (s == null) return block;
        String half = stateValue(s, "half");
        if ("upper".equals(half)) return block.getRelative(BlockFace.DOWN);
        return block;
    }

    public static String facingOf(Block lower) {
        String f = stateValue(state(lower), "facing");
        return f == null ? "north" : f;
    }

    public static ItemStack buildItem(String id, int amount) {
        if (id == null) return null;
        if (!id.contains(":")) id = "waystones:" + id;
        try {
            BukkitItemDefinition def = CraftEngineItems.byId(id);
            if (def == null) return null;
            ItemStack item = def.buildBukkitItem();
            if (item == null) return null;
            if (amount > 1) item.setAmount(amount);
            return item;
        } catch (Throwable t) {
            return null;
        }
    }

    public static String customItemId(ItemStack item) {
        if (item == null || item.getType() == Material.AIR) return null;
        try {
            if (!CraftEngineItems.isCustomItem(item)) return null;
            Key k = CraftEngineItems.getCustomItemId(item);
            if (k == null) return null;
            return k.namespace() + ":" + k.value();
        } catch (Throwable t) {
            return null;
        }
    }

    public static List<String> loreOf(ItemMeta meta) {
        List<String> lore = meta == null ? null : meta.getLore();
        return lore == null ? new ArrayList<>() : new ArrayList<>(lore);
    }
}