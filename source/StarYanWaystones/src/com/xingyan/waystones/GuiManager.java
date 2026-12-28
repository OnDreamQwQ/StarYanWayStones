package com.xingyan.waystones;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * 目的地选择 / 管理石碑 / 管理列表 / 删除确认 / 重命名输入框 —— 全部使用 Paper Dialog（1.21.6+ 新版对话框菜单）。
 * 页面内所有操作项均为按钮（ActionButton），兼容 Java 与 Geyser 基岩版表单；按钮通过 /ws _dlg 子命令执行。
 */
public class GuiManager {
    public enum Source {WAYSTONE, SHARESTONE, PORTSTONE, WARP_SCROLL, WARP_STONE, COMMAND}

    /** 选点页上下文，用于管理页/确认页的“返回”回到原来的选点页。 */
    public static class SelectionContext {
        public final Source source;
        public final String sourceUid;
        public final String color;
        public int page;

        public SelectionContext(Source source, String sourceUid, String color, int page) {
            this.source = source;
            this.sourceUid = sourceUid;
            this.color = color;
            this.page = page;
        }
    }

    public static class PendingRename {
        public final String uid;
        public final long expireAt;
        public final SelectionContext backCtx;

        PendingRename(String uid, long expireAt, SelectionContext backCtx) {
            this.uid = uid;
            this.expireAt = expireAt;
            this.backCtx = backCtx;
        }
    }

    public final Map<UUID, PendingRename> pendingRenames = new HashMap<>();
    /** 每个玩家当前的目的地搜索关键词（用于翻页/返回时保持筛选）。 */
    private final Map<UUID, String> searchTerms = new ConcurrentHashMap<>();

    private final StarYanWaystonesPlugin plugin;

    public GuiManager(StarYanWaystonesPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ 通用 Dialog 工具

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexCharacter('#')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    private static Component legacy(String s) {
        return LEGACY.deserialize(s == null ? "" : s.replace('\u00a7', '&'));
    }

    private static Component joinLines(List<Component> lines) {
        Component out = Component.empty();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) out = out.append(Component.newline());
            out = out.append(lines.get(i));
        }
        return out;
    }

    private DialogAction click(Consumer<Player> handler) {
        return DialogAction.customClick((response, audience) -> {
            if (audience instanceof Player p) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (p.isOnline()) handler.accept(p);
                });
            }
        }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(30)).build());
    }

    private ActionButton button(Component label, Component tooltip, Consumer<Player> onClick) {
        return ActionButton.builder(label)
                .tooltip(tooltip == null ? label : tooltip)
                .action(click(onClick))
                .build();
    }

    /** 每个页面底部兜底的关闭按钮（正文操作已全部改成可点击文字）。 */
    private ActionButton closeButton() {
        ActionButton close = button(legacy("&c✕ 关闭"), legacy("&7关闭当前界面"),
                p -> p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 0.9f));
        return ActionButton.builder(close.label())
                .tooltip(legacy("&7关闭当前界面"))
                .width(150)
                .action(close.action())
                .build();
    }

    /** 通过原版 dialog 按钮动作执行内部子命令，Java 与 Geyser 基岩版都能触发。 */
    private ActionButton commandButton(Component label, Component tooltip, String command) {
        return ActionButton.builder(label)
                .tooltip(tooltip == null ? label : tooltip)
                .width(220)
                .action(DialogAction.staticAction(ClickEvent.runCommand(command)))
                .build();
    }

    private Dialog makeButtonDialog(Component title, List<DialogBody> body, List<ActionButton> buttons) {
        return makeButtonDialog(title, body, buttons, null);
    }

    private Dialog makeButtonDialog(Component title, List<DialogBody> body, List<ActionButton> buttons,
                                    List<DialogInput> inputs) {
        DialogBase.Builder baseBuilder = DialogBase.builder(title)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(body);
        if (inputs != null && !inputs.isEmpty()) {
            baseBuilder.inputs(inputs);
        }
        DialogBase base = baseBuilder.build();
        return Dialog.create(factory -> factory.empty().base(base)
                .type(DialogType.multiAction(buttons, closeButton(), 1)));
    }

    private static DialogBody bodyLine(Component c) {
        return DialogBody.plainMessage(c, 300);
    }

    private String enc(String s) {
        return (s == null || s.isEmpty()) ? "-" : s;
    }

    private String dec(String s) {
        return (s == null || "-".equals(s)) ? null : s;
    }

    /** 将上下文编码成 4 个命令参数：<source> <sourceUid> <color> <page>。 */
    private String ctxArgs(SelectionContext ctx) {
        if (ctx == null) return "COMMAND - - 0";
        return ctx.source.name() + " " + enc(ctx.sourceUid) + " " + enc(ctx.color) + " " + ctx.page;
    }

    private SelectionContext parseCtx(String[] args, int start) {
        Source src = Source.COMMAND;
        try {
            if (start < args.length) src = Source.valueOf(args[start].toUpperCase());
        } catch (Throwable ignored) {
        }
        String uid = start + 1 < args.length ? dec(args[start + 1]) : null;
        String color = start + 2 < args.length ? dec(args[start + 2]) : null;
        int page = 0;
        try {
            if (start + 3 < args.length) page = Integer.parseInt(args[start + 3]);
        } catch (Throwable ignored) {
        }
        return new SelectionContext(src, uid, color, Math.max(0, page));
    }

    private String worldDisplay(String worldName) {
        if (worldName == null) return "未知";
        switch (worldName) {
            case "world":
                return "主世界";
            case "world_nether":
                return "下界";
            case "world_the_end":
                return "末地";
            default:
                return worldName;
        }
    }

    private String shortLabel(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max - 1) + "…";
    }

    private String tipLine(Waystone w, Player player) {
        StringBuilder sb = new StringBuilder();
        sb.append(plugin.messages.raw("lore_world", worldDisplay(w.world))).append("\n");
        sb.append(plugin.messages.raw("lore_pos", w.x, w.y, w.z)).append("\n");
        if (player.getWorld().getName().equals(w.world) && w.bukkitWorld() != null) {
            double d = player.getLocation().distance(w.center());
            sb.append(plugin.messages.raw("lore_distance", (int) Math.round(d))).append("\n");
        } else {
            sb.append(plugin.messages.raw("lore_distance_dim")).append("\n");
        }
        int cost = plugin.teleport.computeXpCost(player, w, false);
        sb.append(plugin.messages.raw("lore_cost", cost)).append("\n");
        sb.append(plugin.messages.text("lore_click"));
        return sb.toString();
    }

    // ------------------------------------------------------------------ 选择目的地

    public void openSelection(Player player, Source source, String sourceUid, String color) {
        searchTerms.remove(player.getUniqueId());
        showSelection(player, new SelectionContext(source, sourceUid, color, 0));
    }

    private List<Waystone> collectTargets(Player player, SelectionContext ctx) {
        List<Waystone> targets = new ArrayList<>();
        if (ctx.source == Source.SHARESTONE) {
            // 共享石碑：只能传送到同色的其他共享石碑
            for (Waystone w : plugin.store.sharestonesOfColor(ctx.color)) {
                if (ctx.sourceUid != null && ctx.sourceUid.equals(w.uid)) continue;
                if (plugin.teleport.isIntact(w)) targets.add(w);
            }
        } else if (ctx.source == Source.PORTSTONE) {
            // 传送石座：能传送到自己已激活的普通传送石碑，以及同色共享石碑（单向，石座本身不能作为目的地）
            for (Waystone w : plugin.store.selectionTargets(player)) {
                if (plugin.teleport.isIntact(w)) targets.add(w);
            }
            if (ctx.color != null) {
                for (Waystone w : plugin.store.sharestonesOfColor(ctx.color)) {
                    if (targets.contains(w)) continue;
                    if (plugin.teleport.isIntact(w)) targets.add(w);
                }
            }
        } else {
            for (Waystone w : plugin.store.selectionTargets(player)) {
                if (plugin.teleport.isIntact(w)) targets.add(w);
            }
        }
        return targets;
    }

    private boolean isBlockSource(Source s) {
        return s == Source.WAYSTONE || s == Source.SHARESTONE || s == Source.PORTSTONE;
    }

    public void showSelection(Player player, SelectionContext ctx) {
        List<Waystone> targets = collectTargets(player, ctx);
        boolean shareOnly = ctx.source == Source.SHARESTONE;
        if (targets.isEmpty()) {
            if (shareOnly) {
                Waystone src = plugin.store.byUid(ctx.sourceUid);
                String cat = src != null ? WaystoneKind.categoryName(src.typeId) : "共享石碑";
                player.sendMessage(plugin.messages.prefixed("no_targets_share", cat));
            } else {
                player.sendMessage(plugin.messages.prefixed("no_targets"));
            }
            return;
        }

        // 按关键词筛选（公共名称、个人别名、世界名均可搜索，不区分大小写）
        String query = searchTerms.getOrDefault(player.getUniqueId(), "");
        String normalized = query.trim().toLowerCase(Locale.ROOT);
        int totalBeforeSearch = targets.size();
        if (!normalized.isEmpty()) {
            List<Waystone> filtered = new ArrayList<>();
            for (Waystone w : targets) {
                String alias = plugin.store.aliasOf(w, player.getUniqueId());
                String hay = (w.displayName() + " " + (alias == null ? "" : alias) + " " + worldDisplay(w.world))
                        .toLowerCase(Locale.ROOT);
                if (hay.contains(normalized)) filtered.add(w);
            }
            targets = filtered;
        }

        int size = targets.size();
        int perPage = 9;
        int pages = size <= perPage ? 1 : (size + perPage - 1) / perPage;
        if (ctx.page < 0) ctx.page = 0;
        if (ctx.page >= pages) ctx.page = pages - 1;
        int start = ctx.page * perPage;

        List<DialogBody> body = new ArrayList<>();
        Waystone sourceStone = ctx.sourceUid == null ? null : plugin.store.byUid(ctx.sourceUid);
        if (sourceStone != null) {
            body.add(bodyLine(legacy("&7当前位置：&f" + plugin.store.displayNameFor(sourceStone, player))));
        }
        // 最上面固定提示
        body.add(bodyLine(Component.text("点击目的地进行传送", NamedTextColor.GRAY)));
        if (!normalized.isEmpty()) {
            body.add(bodyLine(legacy("&7搜索：&f" + shortLabel(query, 24) + " &8· &7命中 &f" + size + "&7 个目的地")));
        }
        body.add(bodyLine(legacy("&8第 " + (ctx.page + 1) + "/" + pages + " 页")));

        List<DialogInput> inputs = new ArrayList<>();
        inputs.add(DialogInput.text("search", legacy("&e搜索目的地 &8(名称 / 世界)"))
                .initial(query)
                .maxLength(32)
                .width(300)
                .build());

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(ActionButton.builder(legacy("&b🔍 搜索"))
                .tooltip(legacy("&7输入关键词后点击搜索；留空搜索显示全部"))
                .width(220)
                .action(DialogAction.customClick((response, audience) -> {
                    String raw = null;
                    try {
                        raw = response == null ? null : response.getText("search");
                    } catch (Throwable ignored) {
                    }
                    final String cleaned = raw == null ? "" : shortLabel(raw.trim(), 32);
                    if (audience instanceof Player pl) {
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (!pl.isOnline()) return;
                            if (cleaned.isEmpty()) searchTerms.remove(pl.getUniqueId());
                            else searchTerms.put(pl.getUniqueId(), cleaned);
                            ctx.page = 0;
                            showSelection(pl, ctx);
                        });
                    }
                }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(30)).build()))
                .build());
        if (!normalized.isEmpty()) {
            buttons.add(ActionButton.builder(legacy("&7✖ 清除搜索"))
                    .tooltip(legacy("&7清除关键词并显示全部目的地"))
                    .width(220)
                    .action(DialogAction.customClick((response, audience) -> {
                        if (audience instanceof Player pl) {
                            Bukkit.getScheduler().runTask(plugin, () -> {
                                if (!pl.isOnline()) return;
                                searchTerms.remove(pl.getUniqueId());
                                ctx.page = 0;
                                showSelection(pl, ctx);
                            });
                        }
                    }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(30)).build()))
                    .build());
        }
        if (size == 0) {
            body.add(bodyLine(legacy("&c没有找到匹配「&f" + shortLabel(query, 24) + "&c」的目的地，请更换关键词")));
        }
        for (int slot = 0; slot < perPage; slot++) {
            int idx = start + slot;
            if (idx >= size) break;
            Waystone w = targets.get(idx);
            String publicName = shortLabel(w.displayName(), 24);
            String personalAlias = plugin.store.aliasOf(w, player.getUniqueId());
            Component tip = legacy("&7" + tipLine(w, player));
            String label = "&e▸ &f" + publicName + " &7· " + worldDisplay(w.world);
            if (personalAlias != null) {
                label += " &8| &d别名：" + shortLabel(personalAlias, 24);
            }
            buttons.add(commandButton(legacy(label), tip,
                    "/ws _dlg tp " + ctxArgs(ctx) + " " + w.uid));
        }

        if (pages > 1) {
            if (ctx.page > 0) {
                buttons.add(commandButton(legacy("&a‹ " + plugin.messages.raw("prev_page")),
                        legacy("&7" + plugin.messages.raw("prev_page")),
                        "/ws _dlg page " + ctxArgs(ctx) + " " + (ctx.page - 1)));
            }
            if (ctx.page < pages - 1) {
                buttons.add(commandButton(legacy("&a" + plugin.messages.raw("next_page") + " ›"),
                        legacy("&7" + plugin.messages.raw("next_page")),
                        "/ws _dlg page " + ctxArgs(ctx) + " " + (ctx.page + 1)));
            }
        }

        // 个人别名设置单独放在底部入口，目的地按钮保持干净
        buttons.add(commandButton(legacy("&d✎ 个人别名"),
                legacy("&7设置仅自己可见的目的地名称（不影响其他人）"),
                "/ws _dlg aliaspick " + ctxArgs(ctx) + " 0"));

        // “管理石碑”放到目的地列表最下方
        buttons.add(commandButton(legacy("&e✦ " + plugin.messages.raw("manage_button")),
                legacy("&7管理传送石碑"), "/ws _dlg manage " + ctxArgs(ctx)));

        Dialog dialog = makeButtonDialog(legacy(plugin.messages.text("title.select")), body, buttons, inputs);
        player.showDialog(dialog);
    }

    private void handleTeleportClick(Player p, SelectionContext ctx, String targetUid) {
        Waystone target = plugin.store.byUid(targetUid);
        if (target == null || !plugin.teleport.isIntact(target)) {
            p.sendMessage(plugin.messages.prefixed("waystone_missing"));
            return;
        }
        if (isBlockSource(ctx.source)) {
            Waystone src = plugin.store.byUid(ctx.sourceUid);
            if (src == null || !plugin.teleport.isIntact(src)) {
                p.sendMessage(plugin.messages.prefixed("waystone_missing"));
                return;
            }
            Location sc = src.center();
            if (sc == null || !p.getWorld().equals(sc.getWorld()) || p.getLocation().distance(sc) > 8.0) {
                p.sendMessage(plugin.messages.prefixed("too_far_from_waystone"));
                return;
            }
        }
        int cost = plugin.teleport.computeXpCost(p, target, false);
        TeleportService.Result r = plugin.teleport.teleport(p, target, false);
        if (r == TeleportService.Result.SUCCESS) {
            if (ctx.source == Source.WARP_SCROLL) {
                plugin.itemUse.consumeOneAnywhere(p, "waystones:warp_scroll");
            } else if (ctx.source == Source.WARP_STONE) {
                plugin.itemUse.damageWarpStone(p);
            }
            p.sendMessage(plugin.messages.prefixed("teleported", plugin.store.displayNameFor(target, p)));
        } else {
            plugin.itemUse.sendResult(p, r, cost);
        }
    }

    // ------------------------------------------------------------------ 管理入口

    private void handleManageButton(Player p, SelectionContext ctx) {
        if (ctx.source == Source.WAYSTONE && ctx.sourceUid != null) {
            Waystone src = plugin.store.byUid(ctx.sourceUid);
            if (src != null && src.isNormalWaystone()) {
                openEdit(p, src, ctx);
                return;
            }
        }
        openManagePicker(p, ctx, 0);
    }

    private List<Waystone> collectManageable(Player p) {
        List<Waystone> out = new ArrayList<>();
        String uuid = p.getUniqueId().toString();
        for (Waystone w : plugin.store.all()) {
            if (!w.isNormalWaystone()) continue;
            if (!(p.isOp() || w.isOwner(uuid))) continue;
            if (!plugin.teleport.isIntact(w)) continue;
            out.add(w);
        }
        return out;
    }

    public void openManagePicker(Player p, SelectionContext backCtx, int pickerPage) {
        List<Waystone> list = collectManageable(p);
        if (list.isEmpty()) {
            p.sendMessage(plugin.messages.prefixed("no_manageable"));
            showSelection(p, backCtx);
            return;
        }
        int size = list.size();
        int perPage = 9;
        int pages = size <= perPage ? 1 : (size + perPage - 1) / perPage;
        if (pickerPage < 0) pickerPage = 0;
        if (pickerPage >= pages) pickerPage = pages - 1;
        int start = pickerPage * perPage;

        List<DialogBody> body = new ArrayList<>();
        body.add(bodyLine(Component.text("选择要管理的传送石碑", NamedTextColor.GRAY)));
        body.add(bodyLine(legacy("&8第 " + (pickerPage + 1) + "/" + pages + " 页")));

        List<ActionButton> buttons = new ArrayList<>();
        for (int slot = 0; slot < perPage; slot++) {
            int idx = start + slot;
            if (idx >= size) break;
            Waystone w = list.get(idx);
            List<Component> tip = new ArrayList<>();
            tip.add(legacy("&7" + plugin.messages.raw("lore_world", worldDisplay(w.world))));
            tip.add(legacy("&7" + plugin.messages.raw("lore_pos", w.x, w.y, w.z)));
            tip.add(legacy("&7可见性：" + visibilityLabel(w.visibility)));
            tip.add(legacy("&e点击管理"));
            String text = "&e▸ &f" + shortLabel(w.displayName(), 24) + " &7· " + worldDisplay(w.world);
            buttons.add(commandButton(legacy(text), joinLines(tip),
                    "/ws _dlg open " + w.uid + " " + ctxArgs(backCtx)));
        }

        if (pages > 1) {
            if (pickerPage > 0) {
                buttons.add(commandButton(legacy("&a‹ " + plugin.messages.raw("prev_page")),
                        legacy("&7" + plugin.messages.raw("prev_page")),
                        "/ws _dlg mpage " + (pickerPage - 1) + " " + ctxArgs(backCtx)));
            }
            if (pickerPage < pages - 1) {
                buttons.add(commandButton(legacy("&a" + plugin.messages.raw("next_page") + " ›"),
                        legacy("&7" + plugin.messages.raw("next_page")),
                        "/ws _dlg mpage " + (pickerPage + 1) + " " + ctxArgs(backCtx)));
            }
        }

        buttons.add(commandButton(legacy("&e‹ " + plugin.messages.raw("manage_back")),
                legacy("&7返回目的地选择"), "/ws _dlg back " + ctxArgs(backCtx)));

        Dialog dialog = makeButtonDialog(legacy(plugin.messages.text("title.manage_picker")), body, buttons);
        p.showDialog(dialog);
    }

    // ------------------------------------------------------------------ 管理石碑页

    public void openEdit(Player p, Waystone w) {
        SelectionContext back = new SelectionContext(Source.WAYSTONE,
                w != null && w.isNormalWaystone() ? w.uid : null, null, 0);
        openEdit(p, w, back);
    }

    public void openEdit(Player p, Waystone w, SelectionContext backCtx) {
        if (w == null) return;
        boolean canEdit = p.isOp() || w.isOwner(p.getUniqueId().toString());
        if (!canEdit) {
            p.sendMessage(plugin.messages.prefixed("only_owner_edit"));
            return;
        }
        if (!w.isNormalWaystone()) return;
        if (backCtx == null) {
            backCtx = new SelectionContext(Source.WAYSTONE, w.uid, null, 0);
        }
        final SelectionContext back = backCtx;

        List<DialogBody> body = new ArrayList<>();
        body.add(bodyLine(legacy("&7名称：&f" + w.displayName())));
        body.add(bodyLine(legacy("&7可见性：&f" + visibilityLabel(w.visibility))));
        body.add(bodyLine(legacy("&7位置：&f" + worldDisplay(w.world) + " " + w.x + ", " + w.y + ", " + w.z)));

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(commandButton(legacy("&e✎ " + plugin.messages.raw("edit_rename")),
                legacy("&7" + plugin.messages.text("edit_rename_lore", w.displayName())),
                "/ws _dlg rename " + w.uid + " " + ctxArgs(back)));
        buttons.add(commandButton(legacy("&e◈ " + plugin.messages.raw("edit_visibility", visibilityLabel(w.visibility))),
                legacy("&7" + plugin.messages.text("edit_visibility_lore")),
                "/ws _dlg vis " + w.uid + " " + ctxArgs(back)));
        buttons.add(commandButton(legacy("&c✖ " + plugin.messages.raw("edit_delete")),
                legacy("&7" + plugin.messages.text("edit_delete_lore")),
                "/ws _dlg askdel " + w.uid + " " + ctxArgs(back)));
        buttons.add(commandButton(legacy("&e‹ " + plugin.messages.raw("manage_back")),
                legacy("&7返回目的地选择"), "/ws _dlg back " + ctxArgs(back)));

        Dialog dialog = makeButtonDialog(legacy(plugin.messages.text("title.edit")), body, buttons);
        p.showDialog(dialog);
    }

    private void toggleVisibility(Player pl, String uid, SelectionContext back) {
        Waystone rec = plugin.store.byUid(uid);
        if (rec == null) {
            pl.sendMessage(plugin.messages.prefixed("waystone_missing"));
            return;
        }
        if (!(pl.isOp() || rec.isOwner(pl.getUniqueId().toString()))) {
            pl.sendMessage(plugin.messages.prefixed("only_owner_edit"));
            return;
        }
        List<String> opts = new ArrayList<>();
        opts.add("ACTIVATION");
        if (plugin.allowGlobalVisibility || pl.isOp()) opts.add("GLOBAL");
        opts.add("SHARD_ONLY");
        int i = opts.indexOf(rec.visibility);
        String next = opts.get((i + 1) % opts.size());
        rec.visibility = next;
        plugin.store.save();
        pl.playSound(pl.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
        pl.sendMessage(plugin.messages.prefixed("visibility_set", visibilityLabel(next)));
        openEdit(pl, rec, back);
    }

    public static String visibilityLabel(String v) {
        if ("GLOBAL".equals(v)) return "所有人可见";
        if ("SHARD_ONLY".equals(v)) return "通过共鸣碎片进行传送";
        return "激活后可见";
    }

    // ------------------------------------------------------------------ 个人别名设置

    public void openAliasPicker(Player p, SelectionContext backCtx, int pickerPage) {
        final SelectionContext back = backCtx == null
                ? new SelectionContext(Source.COMMAND, null, null, 0) : backCtx;
        List<Waystone> list = new ArrayList<>();
        for (Waystone w : plugin.store.selectionTargets(p)) {
            if (!w.isNormalWaystone() || w.isGlobal()) continue;
            if (!plugin.teleport.isIntact(w)) continue;
            list.add(w);
        }
        if (list.isEmpty()) {
            p.sendMessage(legacy("&8[&3传送石碑&8] &7没有可以设置个人别名的石碑"));
            showSelection(p, back);
            return;
        }
        int size = list.size();
        int perPage = 9;
        int pages = size <= perPage ? 1 : (size + perPage - 1) / perPage;
        if (pickerPage < 0) pickerPage = 0;
        if (pickerPage >= pages) pickerPage = pages - 1;
        int start = pickerPage * perPage;

        List<DialogBody> body = new ArrayList<>();
        body.add(bodyLine(Component.text("选择要设置个人别名的传送石碑（仅自己可见）", NamedTextColor.GRAY)));
        body.add(bodyLine(legacy("&8第 " + (pickerPage + 1) + "/" + pages + " 页")));

        List<ActionButton> buttons = new ArrayList<>();
        for (int slot = 0; slot < perPage; slot++) {
            int idx = start + slot;
            if (idx >= size) break;
            Waystone w = list.get(idx);
            String alias = plugin.store.aliasOf(w, p.getUniqueId());
            String text = "&d✎ &f" + shortLabel(w.displayName(), 24) + " &7· " + worldDisplay(w.world);
            if (alias != null) text += " &8| &d别名：" + shortLabel(alias, 24);
            buttons.add(commandButton(legacy(text),
                    legacy("&7点击设置或修改个人别名（不影响其他人）"),
                    "/ws _dlg palias " + w.uid + " " + ctxArgs(back)));
        }
        if (pages > 1) {
            if (pickerPage > 0) {
                buttons.add(commandButton(legacy("&a‹ " + plugin.messages.raw("prev_page")),
                        legacy("&7" + plugin.messages.raw("prev_page")),
                        "/ws _dlg aliaspick " + ctxArgs(back) + " " + (pickerPage - 1)));
            }
            if (pickerPage < pages - 1) {
                buttons.add(commandButton(legacy("&a" + plugin.messages.raw("next_page") + " ›"),
                        legacy("&7" + plugin.messages.raw("next_page")),
                        "/ws _dlg aliaspick " + ctxArgs(back) + " " + (pickerPage + 1)));
            }
        }
        buttons.add(commandButton(legacy("&e‹ " + plugin.messages.raw("manage_back")),
                legacy("&7返回目的地选择"), "/ws _dlg back " + ctxArgs(back)));

        Dialog dialog = makeButtonDialog(legacy("&d个人别名设置"), body, buttons);
        p.showDialog(dialog);
    }

    // ------------------------------------------------------------------ 新版 Dialog 重命名输入框

    private void openRenameDialog(Player p, Waystone w, SelectionContext backCtx) {
        if (w == null) return;
        if (!(p.isOp() || w.isOwner(p.getUniqueId().toString()))) {
            p.sendMessage(plugin.messages.prefixed("only_owner_edit"));
            return;
        }
        if (!w.isNormalWaystone()) return;
        final SelectionContext back = backCtx == null
                ? new SelectionContext(Source.WAYSTONE, w.uid, null, 0) : backCtx;
        final String uid = w.uid;
        int max = Math.max(1, plugin.maxNameLength);

        List<DialogBody> body = new ArrayList<>();
        body.add(bodyLine(legacy("&7请输入新的传送石碑名称（最多 &f" + max + " &7个字符）")));

        DialogInput input = DialogInput.text("name", legacy("&e石碑名称"))
                .initial(w.name == null ? "" : w.name)
                .maxLength(max)
                .width(260)
                .build();

        ActionButton confirm = ActionButton.builder(legacy("&a✔ 确认"))
                .tooltip(legacy("&7保存新的石碑名称"))
                .width(120)
                .action(DialogAction.customClick((response, audience) -> {
                    String raw = response == null ? null : response.getText("name");
                    if (audience instanceof Player pl) {
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (pl.isOnline()) completeRenameFromDialog(pl, uid, raw, back);
                        });
                    }
                }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(30)).build()))
                .build();

        ActionButton cancel = ActionButton.builder(legacy("&c✖ 取消"))
                .tooltip(legacy("&7取消并返回管理页"))
                .width(120)
                .action(DialogAction.staticAction(ClickEvent.runCommand(
                        "/ws _dlg open " + uid + " " + ctxArgs(back))))
                .build();

        DialogBase base = DialogBase.builder(legacy("&6重命名传送石碑"))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(body)
                .inputs(List.of(input))
                .build();
        Dialog dialog = Dialog.create(factory -> factory.empty().base(base)
                .type(DialogType.confirmation(confirm, cancel)));
        p.showDialog(dialog);
    }

    private void completeRenameFromDialog(Player p, String uid, String rawText, SelectionContext back) {
        String text = rawText == null ? "" : rawText.trim();
        text = ChatColor.stripColor(text).replace("&", "").replaceAll("[\\p{Cntrl}]", "").trim();
        if (text.isEmpty()) {
            p.sendMessage(legacy("&8[&3传送石碑&8] &c名称不能为空"));
            Waystone rec = plugin.store.byUid(uid);
            if (rec != null) openRenameDialog(p, rec, back);
            return;
        }
        if (text.length() > plugin.maxNameLength) text = text.substring(0, plugin.maxNameLength);
        Waystone w = plugin.store.byUid(uid);
        if (w == null || !w.isNormalWaystone()) {
            p.sendMessage(plugin.messages.prefixed("waystone_missing"));
            return;
        }
        if (!(p.isOp() || w.isOwner(p.getUniqueId().toString()))) {
            p.sendMessage(plugin.messages.prefixed("only_owner_edit"));
            return;
        }
        w.name = text;
        plugin.store.save();
        plugin.visuals.refreshName(w);
        p.sendMessage(plugin.messages.prefixed("renamed", text));
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
        if (p.isOnline()) openEdit(p, w, back);
    }

    // ------------------------------------------------------------------ 个人别名（仅自己可见）

    private void openAliasDialog(Player p, Waystone w, SelectionContext backCtx) {
        if (w == null) return;
        if (w.isGlobal()) {
            p.sendMessage(legacy("&8[&3传送石碑&8] &e公共传送石碑使用公共名称，不能设置个人别名"));
            showSelection(p, backCtx);
            return;
        }
        final SelectionContext back = backCtx == null
                ? new SelectionContext(Source.COMMAND, null, null, 0) : backCtx;
        final String uid = w.uid;
        int max = Math.max(1, plugin.maxNameLength);
        String currentAlias = plugin.store.aliasOf(w, p.getUniqueId());

        List<DialogBody> body = new ArrayList<>();
        body.add(bodyLine(legacy("&7设置一个只有你自己能看到的名称")));
        body.add(bodyLine(legacy("&8当前公共名称：&f" + w.displayName())));
        body.add(bodyLine(legacy("&7留空保存可恢复默认名称（最多 &f" + max + " &7个字符）")));

        DialogInput input = DialogInput.text("alias", legacy("&d个人名称"))
                .initial(currentAlias == null ? "" : currentAlias)
                .maxLength(max)
                .width(260)
                .build();

        ActionButton confirm = ActionButton.builder(legacy("&a✔ 确认"))
                .tooltip(legacy("&7保存个人名称（仅自己可见）"))
                .width(120)
                .action(DialogAction.customClick((response, audience) -> {
                    String raw = response == null ? null : response.getText("alias");
                    if (audience instanceof Player pl) {
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (pl.isOnline()) completeAliasFromDialog(pl, uid, raw, back);
                        });
                    }
                }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(30)).build()))
                .build();

        ActionButton cancel = ActionButton.builder(legacy("&c✖ 取消"))
                .tooltip(legacy("&7取消并返回目的地选择"))
                .width(120)
                .action(DialogAction.staticAction(ClickEvent.runCommand(
                        "/ws _dlg back " + ctxArgs(back))))
                .build();

        DialogBase base = DialogBase.builder(legacy("&d设置个人名称"))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(body)
                .inputs(List.of(input))
                .build();
        Dialog dialog = Dialog.create(factory -> factory.empty().base(base)
                .type(DialogType.confirmation(confirm, cancel)));
        p.showDialog(dialog);
    }

    private void completeAliasFromDialog(Player p, String uid, String rawText, SelectionContext back) {
        Waystone w = plugin.store.byUid(uid);
        if (w == null) {
            p.sendMessage(plugin.messages.prefixed("waystone_missing"));
            return;
        }
        if (w.isGlobal()) {
            p.sendMessage(legacy("&8[&3传送石碑&8] &e公共传送石碑使用公共名称，不能设置个人别名"));
            showSelection(p, back);
            return;
        }
        String text = rawText == null ? "" : rawText.trim();
        text = ChatColor.stripColor(text).replace("&", "").replaceAll("[\\p{Cntrl}]", "").trim();
        if (text.length() > plugin.maxNameLength) text = text.substring(0, plugin.maxNameLength);
        if (text.isEmpty()) {
            plugin.store.setAlias(w, p.getUniqueId(), null);
            plugin.store.save();
            p.sendMessage(legacy("&8[&3传送石碑&8] &a已恢复默认名称：&f" + w.displayName()));
        } else {
            plugin.store.setAlias(w, p.getUniqueId(), text);
            plugin.store.save();
            p.sendMessage(legacy("&8[&3传送石碑&8] &a已设置个人名称：&f" + text + " &7（仅自己可见）"));
        }
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
        if (p.isOnline()) showSelection(p, back);
    }

    /** 旧聊天栏输入流程保留兼容。 */
    public void completeRename(Player p, PendingRename pr, String rawText) {
        if (pr == null) return;
        if (System.currentTimeMillis() > pr.expireAt) {
            p.sendMessage(plugin.messages.prefixed("rename_timeout"));
            return;
        }
        String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty() || text.equals("取消")) {
            p.sendMessage(plugin.messages.prefixed("rename_timeout"));
            return;
        }
        completeRenameFromDialog(p, pr.uid, text, pr.backCtx);
    }

    // ------------------------------------------------------------------ 删除确认

    public void openConfirm(Player p, Waystone w) {
        openConfirm(p, w, new SelectionContext(Source.WAYSTONE, w.uid, null, 0));
    }

    public void openConfirm(Player p, Waystone w, SelectionContext backCtx) {
        if (w == null) return;
        if (backCtx == null) backCtx = new SelectionContext(Source.WAYSTONE, w.uid, null, 0);
        final SelectionContext back = backCtx;

        List<DialogBody> body = new ArrayList<>();
        body.add(bodyLine(legacy("&7确定要拆除传送石碑「&f" + w.displayName() + "&7」吗？")));
        body.add(bodyLine(legacy("&c这将永久移除该传送石碑（不可恢复）")));

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(commandButton(legacy("&c✔ " + plugin.messages.raw("confirm_delete")),
                legacy("&7" + plugin.messages.text("confirm_delete_lore")),
                "/ws _dlg del " + w.uid));
        buttons.add(commandButton(legacy("&e‹ " + plugin.messages.raw("manage_back")),
                legacy("&7返回管理石碑"), "/ws _dlg open " + w.uid + " " + ctxArgs(back)));

        Dialog dialog = makeButtonDialog(legacy(plugin.messages.text("title.confirm")), body, buttons);
        p.showDialog(dialog);
    }

    /** 编辑界面确认删除：移除世界中的方块（不产生掉落）并清除记录。 */
    public void deleteWaystone(Player p, Waystone w) {
        Waystone rec = plugin.store.byUid(w.uid);
        if (rec == null) return;
        if (!(p.isOp() || rec.isOwner(p.getUniqueId().toString()))) {
            p.sendMessage(plugin.messages.prefixed("only_owner_edit"));
            return;
        }
        World bw = rec.bukkitWorld();
        if (bw != null) {
            Block lower = bw.getBlockAt(rec.x, rec.y, rec.z);
            if (rec.typeId.equals(Util.customBlockId(lower))) {
                if (rec.kind() != WaystoneKind.WARP_PLATE) {
                    Block upper = lower.getRelative(BlockFace.UP);
                    if (rec.typeId.equals(Util.customBlockId(upper))) {
                        CraftEngineBlocks.remove(upper, p, false, false, true);
                    }
                }
                CraftEngineBlocks.remove(lower, p, false, false, true);
            }
        }
        plugin.visuals.removeDisplay(rec);
        plugin.store.remove(rec.uid);
        plugin.store.save();
        p.sendMessage(plugin.messages.prefixed("deleted"));
    }

    // ------------------------------------------------------------------ /ws _dlg 内部命令分发

    /**
     * 处理正文可点击文字触发的内部命令。参数形如：
     * /ws _dlg tp <source> <uid|-> <color|-> <page> <targetUid>
     * /ws _dlg page <source> <uid|-> <color|-> <page> <newPage>
     * /ws _dlg manage <source> <uid|-> <color|-> <page>
     * /ws _dlg open <uid> <source> <uid|-> <color|-> <page>
     * /ws _dlg mpage <pickerPage> <source> <uid|-> <color|-> <page>
     * /ws _dlg rename|vis|askdel <uid> <source> <uid|-> <color|-> <page>
     * /ws _dlg del <uid>
     * /ws _dlg back <source> <uid|-> <color|-> <page>
     */
    public boolean handleDialogCommand(Player p, String[] args) {
        if (args == null || args.length < 2) return true;
        String action = args[1].toLowerCase();
        try {
            switch (action) {
                case "tp": {
                    if (args.length < 7) return true;
                    SelectionContext ctx = parseCtx(args, 2);
                    handleTeleportClick(p, ctx, args[6]);
                    return true;
                }
                case "page": {
                    if (args.length < 7) return true;
                    SelectionContext ctx = parseCtx(args, 2);
                    ctx.page = Math.max(0, Integer.parseInt(args[6]));
                    showSelection(p, ctx);
                    return true;
                }
                case "manage": {
                    if (args.length < 6) return true;
                    handleManageButton(p, parseCtx(args, 2));
                    return true;
                }
                case "back": {
                    if (args.length < 6) return true;
                    showSelection(p, parseCtx(args, 2));
                    return true;
                }
                case "open": {
                    if (args.length < 7) return true;
                    Waystone w = plugin.store.byUid(args[2]);
                    if (w == null) {
                        p.sendMessage(plugin.messages.prefixed("waystone_missing"));
                        return true;
                    }
                    openEdit(p, w, parseCtx(args, 3));
                    return true;
                }
                case "mpage": {
                    if (args.length < 7) return true;
                    int pickerPage = Integer.parseInt(args[2]);
                    openManagePicker(p, parseCtx(args, 3), pickerPage);
                    return true;
                }
                case "rename": {
                    if (args.length < 7) return true;
                    Waystone w = plugin.store.byUid(args[2]);
                    if (w == null) {
                        p.sendMessage(plugin.messages.prefixed("waystone_missing"));
                        return true;
                    }
                    openRenameDialog(p, w, parseCtx(args, 3));
                    return true;
                }
                case "aliaspick": {
                    if (args.length < 7) return true;
                    openAliasPicker(p, parseCtx(args, 2), Integer.parseInt(args[6]));
                    return true;
                }
                case "palias": {
                    if (args.length < 7) return true;
                    Waystone w = plugin.store.byUid(args[2]);
                    if (w == null) {
                        p.sendMessage(plugin.messages.prefixed("waystone_missing"));
                        return true;
                    }
                    openAliasDialog(p, w, parseCtx(args, 3));
                    return true;
                }
                case "vis": {
                    if (args.length < 7) return true;
                    toggleVisibility(p, args[2], parseCtx(args, 3));
                    return true;
                }
                case "askdel": {
                    if (args.length < 7) return true;
                    Waystone w = plugin.store.byUid(args[2]);
                    if (w == null) {
                        p.sendMessage(plugin.messages.prefixed("waystone_missing"));
                        return true;
                    }
                    openConfirm(p, w, parseCtx(args, 3));
                    return true;
                }
                case "del": {
                    if (args.length < 3) return true;
                    Waystone w = plugin.store.byUid(args[2]);
                    if (w != null) deleteWaystone(p, w);
                    return true;
                }
                default:
                    return true;
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("处理对话框内部命令失败: " + action + " -> " + t.getMessage());
            return true;
        }
    }
}
