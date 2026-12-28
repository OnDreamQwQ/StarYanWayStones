package com.xingyan.waystones;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** /waystones (/ws) 主命令。 */
public class CommandHandler implements CommandExecutor, TabCompleter {
    private final StarYanWaystonesPlugin plugin;

    public CommandHandler(StarYanWaystonesPlugin plugin) {
        this.plugin = plugin;
    }

    public static List<String> allGiveIds() {
        Set<String> ids = new LinkedHashSet<>(WaystoneKind.allBlockIds());
        ids.addAll(Arrays.asList(
                "waystones:warp_scroll", "waystones:bound_scroll", "waystones:return_scroll", "waystones:blank_scroll",
                "waystones:warp_stone", "waystones:dormant_shard", "waystones:attuned_shard",
                "waystones:crumbling_attuned_shard", "waystones:deepslate_shard"));
        return new ArrayList<>(ids);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "menu" : args[0].toLowerCase();
        if ("_dlg".equals(sub)) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage(plugin.messages.prefixed("must_be_player"));
                return true;
            }
            plugin.gui.handleDialogCommand(p, args);
            return true;
        }
        switch (sub) {
            case "help":
            case "?":
                return help(sender);
            case "menu":
            case "open":
                if (!(sender instanceof Player p)) {
                    sender.sendMessage(plugin.messages.prefixed("must_be_player"));
                    return true;
                }
                plugin.gui.openSelection(p, GuiManager.Source.COMMAND, null, null);
                return true;
            case "list": {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage(plugin.messages.prefixed("must_be_player"));
                    return true;
                }
                List<Waystone> list = plugin.store.selectionTargets(p);
                p.sendMessage(plugin.messages.prefixed("list_header", list.size()));
                for (Waystone w : list) {
                    p.sendMessage(plugin.messages.text("list_entry",
                            plugin.store.displayNameFor(w, p), w.world, w.x, w.y, w.z));
                }
                return true;
            }
            case "give":
                return give(sender, args);
            case "reload":
                if (!sender.hasPermission("staryanwaystones.admin")) {
                    sender.sendMessage(plugin.messages.prefixed("no_permission"));
                    return true;
                }
                plugin.reloadAll();
                sender.sendMessage(plugin.messages.prefixed("reloaded"));
                return true;
            default:
                sender.sendMessage(plugin.messages.prefixed("unknown_command", sub));
                return true;
        }
    }

    private boolean help(CommandSender sender) {
        sender.sendMessage(plugin.messages.prefixed("help_header"));
        sender.sendMessage(plugin.messages.text("help_menu"));
        sender.sendMessage(plugin.messages.text("help_list"));
        sender.sendMessage(plugin.messages.text("help_admin"));
        return true;
    }

    private boolean give(CommandSender sender, String[] args) {
        if (!sender.hasPermission("staryanwaystones.admin")) {
            sender.sendMessage(plugin.messages.prefixed("no_permission"));
            return true;
        }
        if (args.length < 3) {
            sender.sendMessage(plugin.messages.text("give_usage"));
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(plugin.messages.prefixed("player_not_found", args[1]));
            return true;
        }
        String id = args[2].toLowerCase();
        if (!id.contains(":")) id = "waystones:" + id;
        int count = 1;
        if (args.length >= 4) {
            try {
                count = Integer.parseInt(args[3]);
            } catch (NumberFormatException ex) {
                count = 1;
            }
        }
        count = Math.max(1, Math.min(64, count));
        ItemStack item = Util.buildItem(id, count);
        if (item == null) {
            sender.sendMessage(plugin.messages.prefixed("unknown_item", id));
            return true;
        }
        Map<Integer, ItemStack> left = target.getInventory().addItem(item);
        for (ItemStack rest : left.values()) target.getWorld().dropItemNaturally(target.getLocation(), rest);
        sender.sendMessage(plugin.messages.prefixed("gave_item", count, id, target.getName()));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String s : Arrays.asList("menu", "list", "help", "give", "reload")) {
                if (s.startsWith(args[0].toLowerCase())) out.add(s);
            }
            return out;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase().startsWith(args[1].toLowerCase())) out.add(p.getName());
            }
            return out;
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            for (String s : allGiveIds()) {
                if (s.startsWith(args[2].toLowerCase())) out.add(s);
            }
            return out;
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("give")) {
            out.add("1");
            out.add("64");
        }
        return out;
    }
}