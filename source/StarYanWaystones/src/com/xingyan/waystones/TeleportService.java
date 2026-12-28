package com.xingyan.waystones;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** 传送计算：落点、经验成本、拴绳生物、音效粒子。 */
public class TeleportService {
    public enum Result {
        SUCCESS,
        NOT_ENOUGH_XP,
        TARGET_INVALID,
        CANNOT_TRANSPORT_LEASHED,
        CANNOT_TRANSPORT_LEASHED_DIMENSIONAL,
        TELEPORT_FAILED
    }

    private final StarYanWaystonesPlugin plugin;

    public TeleportService(StarYanWaystonesPlugin plugin) {
        this.plugin = plugin;
    }

    /** 坐标处是否仍是记录对应的 CE 自定义方块。 */
    public boolean isIntact(Waystone w) {
        if (w == null) return false;
        World world = w.bukkitWorld();
        if (world == null) return false;
        Block b = world.getBlockAt(w.x, w.y, w.z);
        String id = Util.customBlockId(b);
        if (w.typeId.equals(id)) return true;
        // 容错：若方块实际是上半格，检查下半格
        if ("upper".equals(Util.stateValue(Util.state(b), "half"))) {
            return w.typeId.equals(Util.customBlockId(b.getRelative(BlockFace.DOWN)));
        }
        return false;
    }

    /** 计算从玩家当前位置传送到目标的经验点消耗。 */
    public int computeXpCost(Player player, Waystone target, boolean fromWarpPlate) {
        if (!plugin.xpCostEnabled || fromWarpPlate) return 0;
        if (target == null) return 0;
        if (target.kind() == WaystoneKind.WAYSTONE && target.isGlobal()) return 0;
        World tw = target.bukkitWorld();
        if (tw == null) return 0;
        if (!tw.equals(player.getWorld())) return Math.max(0, plugin.interdimensionalXpPoints);
        Location tloc = target.center();
        if (tloc == null) return 0;
        double dist = player.getLocation().distance(tloc);
        int cost = (int) (dist * plugin.xpPerBlock);
        if (cost < 0) cost = 0;
        if (cost > plugin.maxXpPoints) cost = plugin.maxXpPoints;
        return cost;
    }

    /** 解析目标落点；目标方块不存在或没有可站立位置时返回 null。 */
    public Location resolveDestination(Waystone target) {
        if (!isIntact(target)) return null;
        World world = target.bukkitWorld();
        if (world == null) return null;
        Location stand = dropPoint(world, target);
        if (target.isWarpPlate()) {
            // 石盘无碰撞（lower_tripwire），落在石盘正上方一格，玩家会自然落到石盘表面
            Location loc = new Location(world, target.x + 0.5, target.y + 1.0, target.z + 0.5);
            Block feet = world.getBlockAt(target.x, target.y + 1, target.z);
            Block head = world.getBlockAt(target.x, target.y + 2, target.z);
            if (!feet.isPassable() || !head.isPassable()) return null;
            return loc;
        }
        String facing = Util.facingOf(world.getBlockAt(target.x, target.y, target.z));
        String[] order = {facing, "east", "west", "south", "north"};
        // 第一轮要求脚下有实体地面
        for (String dir : order) {
            Location loc = sideSpot(world, target, dir, true);
            if (loc != null) return loc;
        }
        // 第二轮放宽为只要两格可通过
        for (String dir : order) {
            Location loc = sideSpot(world, target, dir, false);
            if (loc != null) return loc;
        }
        return null;
    }

    private Location sideSpot(World world, Waystone target, String dir, boolean requireFloor) {
        int dx = 0, dz = 0;
        float yaw = 0f;
        switch (dir) {
            case "north": dz = -1; yaw = 180f; break;
            case "south": dz = 1; yaw = 0f; break;
            case "east": dx = 1; yaw = -90f; break;
            case "west": dx = -1; yaw = 90f; break;
            default: dz = 1; yaw = 0f; break;
        }
        int bx = target.x + dx;
        int bz = target.z + dz;
        Block feet = world.getBlockAt(bx, target.y, bz);
        Block head = world.getBlockAt(bx, target.y + 1, bz);
        if (!feet.isPassable() || !head.isPassable()) return null;
        Block below = world.getBlockAt(bx, target.y - 1, bz);
        if (requireFloor && (below.isPassable() || below.isLiquid())) return null;
        Location loc = new Location(world, bx + 0.5, target.y, bz + 0.5, yaw, 0f);
        loc.getChunk().load();
        return loc;
    }

    /** 绑定卷轴 / 传送石碑记录的通用落点（非石盘从侧面出，石盘站上方）。 */
    private Location dropPoint(World world, Waystone target) {
        return new Location(world, target.x + 0.5, target.y, target.z + 0.5);
    }

    /** 当前世界距离玩家最近的已激活普通石碑。 */
    public Waystone nearestWaystone(Player player) {
        Waystone best = null;
        double bestDist = Double.MAX_VALUE;
        String pw = player.getWorld().getName();
        for (Waystone w : plugin.store.selectionTargets(player)) {
            if (w.kind() != WaystoneKind.WAYSTONE) continue;
            if (!pw.equals(w.world)) continue;
            double dx = (w.x + 0.5) - player.getLocation().getX();
            double dy = (w.y + 0.5) - player.getLocation().getY();
            double dz = (w.z + 0.5) - player.getLocation().getZ();
            double d = dx * dx + dy * dy + dz * dz;
            if (d < bestDist) {
                bestDist = d;
                best = w;
            }
        }
        return best;
    }

    /**
     * 执行传送。
     *
     * @param fromWarpPlate 是否由传送石盘触发（免经验）
     */
    public Result teleport(Player player, Waystone target, boolean fromWarpPlate) {
        if (target == null) return Result.TARGET_INVALID;
        Location dest = resolveDestination(target);
        if (dest == null) return Result.TARGET_INVALID;

        int cost = computeXpCost(player, target, fromWarpPlate);
        if (cost > 0) {
            int have = player.calculateTotalExperiencePoints();
            if (have < cost) return Result.NOT_ENOUGH_XP;
        }

        boolean crossWorld = !player.getWorld().equals(dest.getWorld());
        List<LivingEntity> leashed = new ArrayList<>();
        for (Entity e : player.getNearbyEntities(24, 24, 24)) {
            if (e instanceof LivingEntity le && le.isLeashed()) {
                try {
                    if (player.equals(le.getLeashHolder())) {
                        if (le.getType() == EntityType.WITHER) continue; // 凋灵无法被带走
                        leashed.add(le);
                    }
                } catch (IllegalStateException ignored) {
                }
            }
        }
        if (!leashed.isEmpty()) {
            String mode = plugin.transportLeashed == null ? "enabled" : plugin.transportLeashed.toLowerCase();
            if (mode.equals("disabled")) return Result.CANNOT_TRANSPORT_LEASHED;
            if (mode.equals("no_dimensional") && crossWorld) return Result.CANNOT_TRANSPORT_LEASHED_DIMENSIONAL;
        }

        List<Location> oldLeashLocs = new ArrayList<>();
        for (LivingEntity le : leashed) oldLeashLocs.add(le.getLocation().clone());
        Location from = player.getLocation().clone();

        effects(from);
        if (cost > 0) player.giveExp(-cost);
        boolean ok = player.teleport(dest);
        if (!ok) {
            if (cost > 0) player.giveExp(cost);
            return Result.TELEPORT_FAILED;
        }
        effects(dest);
        for (int i = 0; i < leashed.size(); i++) {
            LivingEntity le = leashed.get(i);
            Location old = oldLeashLocs.get(i);
            Location to = new Location(dest.getWorld(),
                    dest.getX() + (old.getX() - from.getX()),
                    dest.getY() + (old.getY() - from.getY()),
                    dest.getZ() + (old.getZ() - from.getZ()),
                    old.getYaw(), old.getPitch());
            le.teleport(to);
        }
        return Result.SUCCESS;
    }

    public void effects(Location loc) {
        if (loc == null || loc.getWorld() == null) return;
        World w = loc.getWorld();
        Location center = loc.clone().add(0, 1.0, 0);
        w.playSound(loc, Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 1.0f);
        w.spawnParticle(Particle.PORTAL, center, 40, 0.35, 0.6, 0.35, 0.6);
        w.spawnParticle(Particle.REVERSE_PORTAL, center, 10, 0.35, 0.6, 0.35, 0.05);
    }

    /** 把 Result 转成带前缀的消息；NOT_ENOUGH_XP 需调用方另传 cost 处理。 */
    public String resultMessageKey(Result r) {
        switch (r) {
            case NOT_ENOUGH_XP: return "not_enough_xp";
            case TARGET_INVALID: return "waystone_missing";
            case CANNOT_TRANSPORT_LEASHED: return "cannot_transport_leashed";
            case CANNOT_TRANSPORT_LEASHED_DIMENSIONAL: return "cannot_transport_leashed_dimensional";
            case TELEPORT_FAILED: return "teleport_failed";
            default: return null;
        }
    }
}