package ru.settlement;

import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Дизайнерский забор по границе территории. Строится по уровню поселения.
 * Забор из дерева поселения, каменные колонны с фонарями, кусты из листвы и ворота по центру каждой стороны.
 * Забор можно ломать; раз в 10 минут он сам восстанавливается.
 */
public class FenceManager {

    /** kind: -1 проход (ворота), 0 забор, 1 колонна, 2 угол, 3 столб ворот, 4 забор с кустом */
    public record Cell(int x, int z, int kind) {
    }

    private static final int POST_EVERY = 8;
    private static final int BATCH = 60;

    private final SettlementPlugin plugin;
    private final Map<String, BukkitTask> jobs = new HashMap<>();

    public FenceManager(SettlementPlugin plugin) {
        this.plugin = plugin;
    }

    // ---------- форма ----------

    public static List<Cell> perimeter(int bx, int bz, int size) {
        int minX = bx - size / 2 + 1;
        int maxX = bx + size / 2;
        int minZ = bz - size / 2 + 1;
        int maxZ = bz + size / 2;
        int n = size;
        List<Cell> out = new ArrayList<>();
        for (int t = 0; t < n; t++) out.add(cell(minX + t, minZ, t, n));
        for (int t = 1; t < n; t++) out.add(cell(maxX, minZ + t, t, n));
        for (int t = 1; t < n; t++) out.add(cell(maxX - t, maxZ, t, n));
        for (int t = 1; t < n - 1; t++) out.add(cell(minX, maxZ - t, t, n));
        return out;
    }

    private static Cell cell(int x, int z, int t, int n) {
        int mid = n / 2;
        int kind;
        if (t == 0 || t == n - 1) kind = 2;
        else if (Math.abs(t - mid) <= 1) kind = -1;
        else if (Math.abs(t - mid) == 2) kind = 3;
        else if (t % POST_EVERY == 0) kind = 1;
        else if (t % 4 == 2) kind = 4;
        else kind = 0;
        return new Cell(x, z, kind);
    }

    public static Material fenceMaterial(TreeType t) {
        Material m = Material.matchMaterial(t.name() + "_FENCE");
        return m == null ? Material.OAK_FENCE : m;
    }

    private static Material[] pieces(int kind, TreeType type) {
        switch (kind) {
            case 0:
                return new Material[]{fenceMaterial(type)};
            case 4:
                return new Material[]{fenceMaterial(type), type.leaves};
            case 1:
                return new Material[]{Material.STONE_BRICKS, Material.STONE_BRICK_WALL, Material.LANTERN};
            case 2:
                return new Material[]{Material.STONE_BRICKS, Material.STONE_BRICKS, Material.STONE_BRICK_WALL, Material.LANTERN};
            case 3:
                return new Material[]{type.log, type.log, type.log, Material.LANTERN};
            default:
                return new Material[0];
        }
    }

    public static boolean isPalette(Material m, TreeType type) {
        return m == fenceMaterial(type) || m == Material.STONE_BRICKS || m == Material.STONE_BRICK_WALL
                || m == Material.LANTERN || m == type.log || m == type.leaves;
    }

    /** Блок на линии забора и из набора материалов забора? Такие блоки может ломать кто угодно. */
    public boolean isFenceBlock(Settlement s, Block b) {
        if (s.fenceSize <= 0) return false;
        int size = s.fenceSize;
        int minX = s.baseX() - size / 2 + 1;
        int maxX = s.baseX() + size / 2;
        int minZ = s.baseZ() - size / 2 + 1;
        int maxZ = s.baseZ() + size / 2;
        int x = b.getX();
        int z = b.getZ();
        if (x < minX || x > maxX || z < minZ || z > maxZ) return false;
        boolean ring = x == minX || x == maxX || z == minZ || z == maxZ;
        return ring && isPalette(b.getType(), TreeType.from(s.fenceType));
    }

    // ---------- построение ----------

    private int surfaceY(World w, int x, int z) {
        int h = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Block ground = w.getBlockAt(x, h, z);
        if (ground.isLiquid() || !ground.getType().isSolid()) return Integer.MIN_VALUE;
        return h + 1;
    }

    private void place(World w, int x, int y, int z, Material[] pcs) {
        for (int i = 0; i < pcs.length; i++) {
            Block b = w.getBlockAt(x, y + i, z);
            Material want = pcs[i];
            if (b.getType() == want) continue;
            if (!(b.isEmpty() || b.isReplaceable())) break;
            BlockData data = want.createBlockData();
            if (data instanceof Leaves lv) lv.setPersistent(true);
            b.setBlockData(data, true);
        }
    }

    private void removeCell(World w, Cell c, int y, TreeType type) {
        if (y == Integer.MIN_VALUE || c.kind() < 0) return;
        Material[] pcs = pieces(c.kind(), type);
        for (int i = 0; i < pcs.length; i++) {
            Block b = w.getBlockAt(c.x(), y + i, c.z());
            if (b.getType() == pcs[i]) b.setType(Material.AIR, false);
        }
    }

    /** Перестроить забор: убрать старый (по сохранённым высотам) и построить новый под текущий уровень и дерево */
    public void rebuild(Settlement s) {
        World w = Bukkit.getWorld(s.world);
        if (w == null) return;
        String key = SettlementPlugin.key(s.name);
        BukkitTask prev = jobs.remove(key);
        if (prev != null) prev.cancel();

        final int bx = s.baseX();
        final int bz = s.baseZ();
        final int oldSize = s.fenceSize;
        final TreeType oldType = TreeType.from(s.fenceType);
        final int[] oldYs = s.fenceY == null ? new int[0] : s.fenceY;
        final boolean enabled = s.fenceEnabled && s.hasTree && plugin.getConfig().getBoolean("fence.enabled", true);
        final TreeType newType = s.tree();
        final int newSize = plugin.sizeOf(s);
        final List<Cell> oldCells = oldSize > 0 ? perimeter(bx, bz, oldSize) : new ArrayList<>();
        final List<Cell> newCells = enabled ? perimeter(bx, bz, newSize) : new ArrayList<>();
        final int[] newYs = new int[newCells.size()];
        Arrays.fill(newYs, Integer.MIN_VALUE);

        s.fenceSize = enabled ? newSize : 0;
        s.fenceType = newType.name();
        s.fenceY = enabled ? newYs : new int[0];

        BukkitTask task = new BukkitRunnable() {
            int phase = 0;
            int i = 0;

            @Override
            public void run() {
                int budget = BATCH;
                while (budget-- > 0) {
                    if (phase == 0) {
                        if (i >= oldCells.size()) {
                            phase = 1;
                            i = 0;
                            continue;
                        }
                        Cell c = oldCells.get(i);
                        w.getChunkAt(c.x() >> 4, c.z() >> 4);
                        removeCell(w, c, i < oldYs.length ? oldYs[i] : Integer.MIN_VALUE, oldType);
                        i++;
                    } else {
                        if (i >= newCells.size()) {
                            jobs.remove(key);
                            plugin.markDirty();
                            cancel();
                            return;
                        }
                        Cell c = newCells.get(i);
                        if (c.kind() >= 0) {
                            w.getChunkAt(c.x() >> 4, c.z() >> 4);
                            int y = surfaceY(w, c.x(), c.z());
                            newYs[i] = y;
                            if (y != Integer.MIN_VALUE) place(w, c.x(), y, c.z(), pieces(c.kind(), newType));
                        }
                        i++;
                    }
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
        jobs.put(key, task);
    }

    /** Убрать забор совсем (поселение удаляется). Данные берём из копии. */
    public void removeFor(Settlement s) {
        World w = Bukkit.getWorld(s.world);
        if (w == null || s.fenceSize <= 0) return;
        final TreeType type = TreeType.from(s.fenceType);
        final int[] ys = s.fenceY == null ? new int[0] : s.fenceY;
        final List<Cell> cells = perimeter(s.baseX(), s.baseZ(), s.fenceSize);
        BukkitTask prev = jobs.remove(SettlementPlugin.key(s.name));
        if (prev != null) prev.cancel();
        new BukkitRunnable() {
            int i = 0;

            @Override
            public void run() {
                int budget = BATCH;
                while (budget-- > 0) {
                    if (i >= cells.size()) {
                        cancel();
                        return;
                    }
                    Cell c = cells.get(i);
                    w.getChunkAt(c.x() >> 4, c.z() >> 4);
                    removeCell(w, c, i < ys.length ? ys[i] : Integer.MIN_VALUE, type);
                    i++;
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    /** Раз в 10 минут: чиним недостающие части забора в загруженных чанках */
    public void regenAll() {
        for (Settlement s : plugin.allSettlements()) regen(s);
    }

    private void regen(Settlement s) {
        if (s.fenceSize <= 0 || jobs.containsKey(SettlementPlugin.key(s.name))) return;
        World w = Bukkit.getWorld(s.world);
        if (w == null) return;
        List<Cell> cells = perimeter(s.baseX(), s.baseZ(), s.fenceSize);
        int[] ys = s.fenceY;
        if (ys == null || ys.length != cells.size()) return;
        TreeType type = TreeType.from(s.fenceType);
        for (int i = 0; i < cells.size(); i++) {
            Cell c = cells.get(i);
            if (c.kind() < 0 || ys[i] == Integer.MIN_VALUE) continue;
            if (!w.isChunkLoaded(c.x() >> 4, c.z() >> 4)) continue;
            place(w, c.x(), ys[i], c.z(), pieces(c.kind(), type));
        }
    }
}
