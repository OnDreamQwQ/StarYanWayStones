package com.xingyan.waystones;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 传送石碑系列方块类型与默认中文名称。 */
public enum WaystoneKind {
    WAYSTONE, SHARESTONE, PORTSTONE, WARP_PLATE;

    public static final String NS = "waystones:";

    /** 颜色英文 id -> 中文颜色名。 */
    public static final Map<String, String> COLOR_ZH = new LinkedHashMap<>();
    static {
        COLOR_ZH.put("white", "白色");
        COLOR_ZH.put("orange", "橙色");
        COLOR_ZH.put("magenta", "品红色");
        COLOR_ZH.put("light_blue", "淡蓝色");
        COLOR_ZH.put("yellow", "黄色");
        COLOR_ZH.put("lime", "黄绿色");
        COLOR_ZH.put("pink", "粉色");
        COLOR_ZH.put("gray", "灰色");
        COLOR_ZH.put("light_gray", "淡灰色");
        COLOR_ZH.put("cyan", "青色");
        COLOR_ZH.put("purple", "紫色");
        COLOR_ZH.put("blue", "蓝色");
        COLOR_ZH.put("brown", "棕色");
        COLOR_ZH.put("green", "绿色");
        COLOR_ZH.put("red", "红色");
        COLOR_ZH.put("black", "黑色");
    }

    private static final Map<String, String> NAMES = new LinkedHashMap<>();
    static {
        NAMES.put("waystone", "传送石碑");
        NAMES.put("mossy_waystone", "传送石碑（苔石）");
        NAMES.put("sandy_waystone", "传送石碑（砂岩）");
        NAMES.put("blackstone_waystone", "黑石传送石碑");
        NAMES.put("deepslate_waystone", "深板岩传送石碑");
        NAMES.put("end_stone_waystone", "末地石传送石碑");
        NAMES.put("warp_plate", "传送石盘");
        for (String c : COLOR_ZH.keySet()) {
            if (c.equals("white")) continue; // 原模组没有白色共享石碑
            String prefix = coloredPrefix(c, "sharestone");
            NAMES.put(c + "_sharestone", prefix + "共享石碑");
        }
        for (String c : COLOR_ZH.keySet()) {
            if (c.equals("white")) {
                NAMES.put("white_portstone", "传送石座");
            } else {
                NAMES.put(c + "_portstone", coloredPrefix(c, "portstone") + "传送石座");
            }
        }
    }

    private static String coloredPrefix(String color, String suffix) {
        if ("pink".equals(color) && "portstone".equals(suffix)) return "粉红色";
        return COLOR_ZH.getOrDefault(color, color);
    }

    public static WaystoneKind kindOf(String id) {
        if (id == null || !id.startsWith(NS)) return null;
        String v = id.substring(NS.length());
        switch (v) {
            case "warp_plate":
                return WARP_PLATE;
            case "waystone":
            case "mossy_waystone":
            case "sandy_waystone":
            case "blackstone_waystone":
            case "deepslate_waystone":
            case "end_stone_waystone":
                return WAYSTONE;
            default:
                break;
        }
        if (v.endsWith("_sharestone")) return SHARESTONE;
        if (v.endsWith("_portstone")) return PORTSTONE;
        return null;
    }

    public static String colorOf(String id) {
        if (id == null) return "";
        String v = id.startsWith(NS) ? id.substring(NS.length()) : id;
        if (v.endsWith("_sharestone")) return v.substring(0, v.length() - "_sharestone".length());
        if (v.endsWith("_portstone")) return v.substring(0, v.length() - "_portstone".length());
        return "";
    }

    public static String defaultName(String id) {
        if (id == null) return "传送石碑";
        String v = id.startsWith(NS) ? id.substring(NS.length()) : id;
        return NAMES.getOrDefault(v, v);
    }

    /** 共享石碑 / 传送石座 的通用类别名，用于“没有其他可传送的{0}”。 */
    public static String categoryName(String id) {
        WaystoneKind k = kindOf(id);
        if (k == SHARESTONE) return "共享石碑";
        if (k == PORTSTONE) return "传送石座";
        return defaultName(id);
    }

    /** 用于命令行补全、/ws give 的方块 id（带命名空间）。 */
    public static List<String> allBlockIds() {
        List<String> list = new ArrayList<>();
        for (String v : NAMES.keySet()) list.add(NS + v);
        return list;
    }

    /** 碎片物品 id 与对应类型 key 的映射。 */
    public static String shardItemId(String shardType) {
        switch (shardType) {
            case "dormant":
                return NS + "dormant_shard";
            case "attuned":
                return NS + "attuned_shard";
            case "crumbling":
                return NS + "crumbling_attuned_shard";
            case "deepslate":
                return NS + "deepslate_shard";
            default:
                return null;
        }
    }

    public static String shardTypeOfItem(String itemId) {
        if (itemId == null) return null;
        switch (itemId) {
            case "waystones:dormant_shard":
                return "dormant";
            case "waystones:attuned_shard":
                return "attuned";
            case "waystones:crumbling_attuned_shard":
                return "crumbling";
            case "waystones:deepslate_shard":
                return "deepslate";
            default:
                return null;
        }
    }
}