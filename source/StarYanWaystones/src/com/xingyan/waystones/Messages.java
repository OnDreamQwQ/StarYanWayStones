package com.xingyan.waystones;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** 读取 messages.yml，支持 & 颜色码与 {0} {1} 占位符。 */
public class Messages {
    private final StarYanWaystonesPlugin plugin;
    private YamlConfiguration cfg = new YamlConfiguration();

    public Messages(StarYanWaystonesPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        cfg = YamlConfiguration.loadConfiguration(file);
        InputStream in = plugin.getResource("messages.yml");
        if (in != null) {
            YamlConfiguration def = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            cfg.setDefaults(def);
        }
    }

    public String raw(String key, Object... args) {
        String s = cfg.getString(key);
        if (s == null && cfg.getDefaults() != null) {
            s = cfg.getDefaults().getString(key);
        }
        if (s == null) s = key;
        for (int i = 0; i < args.length; i++) {
            s = s.replace("{" + i + "}", String.valueOf(args[i]));
        }
        return s;
    }

    /** 带颜色码但不带前缀。 */
    public String text(String key, Object... args) {
        return Util.legacy(raw(key, args));
    }

    /** 带前缀的聊天消息。 */
    public String prefixed(String key, Object... args) {
        return Util.legacy(cfg.getString("prefix", "")) + text(key, args);
    }

    public String prefix() {
        return Util.legacy(cfg.getString("prefix", ""));
    }
}