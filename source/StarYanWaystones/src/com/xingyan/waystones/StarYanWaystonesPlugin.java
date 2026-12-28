package com.xingyan.waystones;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

/** StarYanWaystones —— 传送石碑（Waystones）模组的 CraftEngine 移植版机制插件。 */
public class StarYanWaystonesPlugin extends JavaPlugin {
    public static StarYanWaystonesPlugin instance;

    public WaystoneStore store;
    public Messages messages;
    public TeleportService teleport;
    public ItemUseManager itemUse;
    public GuiManager gui;
    public WaystoneVisuals visuals;

    public NamespacedKey pdcBound;
    public NamespacedKey pdcName;
    public NamespacedKey pdcVis;
    public NamespacedKey pdcDura;
    public NamespacedKey pdcDisplay;
    public NamespacedKey pdcOverlay;
    public NamespacedKey pdcModel;

    // 配置项
    public boolean xpCostEnabled = true;
    public double xpPerBlock = 0.01;
    public int maxXpPoints = 27;
    public int interdimensionalXpPoints = 27;
    public boolean durabilityCostEnabled = true;
    public int warpStoneDurabilityCost = 80;
    public int warpPlateUseTicks = 15;
    public int warpPlateAttuneTicks = 30;
    public int scrollUseTicks = 32;
    public int warpStoneUseTicks = 32;
    public int maxNameLength = 32;
    public boolean allowGlobalVisibility = true;
    public String transportLeashed = "enabled";

    private WarpPlateTask plateTask;

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        loadSettings();

        pdcBound = new NamespacedKey(this, "bound");
        pdcName = new NamespacedKey(this, "name");
        pdcVis = new NamespacedKey(this, "vis");
        pdcDura = new NamespacedKey(this, "dura");
        pdcDisplay = new NamespacedKey(this, "display_uid");
        pdcOverlay = new NamespacedKey(this, "overlay_uid");
        pdcModel = new NamespacedKey(this, "model_uid");

        messages = new Messages(this);
        messages.load();

        store = new WaystoneStore(this);
        store.load();

        teleport = new TeleportService(this);
        itemUse = new ItemUseManager(this);
        gui = new GuiManager(this);
        visuals = new WaystoneVisuals(this);

        Bukkit.getPluginManager().registerEvents(new InteractionListener(this), this);
        Bukkit.getPluginManager().registerEvents(visuals, this);

        PluginCommand cmd = getCommand("waystones");
        if (cmd != null) {
            CommandHandler handler = new CommandHandler(this);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }

        plateTask = new WarpPlateTask(this);
        plateTask.runTaskTimer(this, 1L, 1L);

        // 已激活石碑周围的少量附魔台粒子
        new WaystoneParticles(this).runTaskTimer(this, 40L, 12L);

        visuals.refreshAll();

        getLogger().info("StarYanWaystones 已启用，加载传送石碑记录 " + store.all().size() + " 条。");
    }

    @Override
    public void onDisable() {
        if (plateTask != null) {
            try {
                plateTask.cancel();
            } catch (Throwable ignored) {
            }
        }
        if (store != null) store.save();
        getLogger().info("StarYanWaystones 已停用。");
    }

    public void loadSettings() {
        reloadConfig();
        xpCostEnabled = getConfig().getBoolean("costs.xp.enabled", true);
        xpPerBlock = getConfig().getDouble("costs.xp.points-per-block", 0.01);
        maxXpPoints = getConfig().getInt("costs.xp.max-points", 27);
        interdimensionalXpPoints = getConfig().getInt("costs.xp.interdimensional-points", 27);
        durabilityCostEnabled = getConfig().getBoolean("costs.warp-stone-durability.enabled", true);
        warpStoneDurabilityCost = getConfig().getInt("costs.warp-stone-durability.points", 80);
        warpPlateUseTicks = getConfig().getInt("warp-plate.use-ticks", 15);
        warpPlateAttuneTicks = getConfig().getInt("warp-plate.attune-ticks", 30);
        scrollUseTicks = getConfig().getInt("scrolls.use-ticks", 32);
        warpStoneUseTicks = getConfig().getInt("items.warp-stone-use-ticks", 32);
        maxNameLength = Math.max(4, getConfig().getInt("settings.max-name-length", 32));
        allowGlobalVisibility = getConfig().getBoolean("settings.allow-global-visibility-by-players", true);
        transportLeashed = getConfig().getString("settings.transport-leashed", "enabled");
    }

    public void reloadAll() {
        loadSettings();
        messages.load();
        store.load();
        if (visuals != null) visuals.refreshAll();
    }
}