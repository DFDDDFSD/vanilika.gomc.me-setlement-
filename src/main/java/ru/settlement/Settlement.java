package ru.settlement;

import org.bukkit.Location;

import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class Settlement {

    public final String name;
    public final UUID owner;
    public String ownerName;
    public final String world;
    /** Центр = основание дерева */
    public final double x, y, z;
    public int level = 1;
    public final Map<UUID, String> members = new LinkedHashMap<>();
    /** id задания -> прогресс */
    public final Map<String, Long> progress = new HashMap<>();

    public boolean hasTree = false;
    /** Название TreeType */
    public String treeType = "CHERRY";
    /** Время следующего нападения (мс) */
    public long nextRaid = 0;
    public int raidsWon = 0;
    /** Номер волны нападения 0..4, после последней сбрасывается */
    public int raidStage = 0;

    /** Права участников (у главы всегда все права) */
    public final Map<UUID, EnumSet<Perm>> perms = new HashMap<>();

    // забор по границе территории
    public boolean fenceEnabled = true;
    public int fenceSize = 0;
    public String fenceType = "CHERRY";
    public int[] fenceY = new int[0];

    // не сохраняется
    public long warnedUntil = 0;
    public Set<Long> treeKeys = Collections.emptySet();

    public Settlement(String name, UUID owner, String ownerName, String world, double x, double y, double z) {
        this.name = name;
        this.owner = owner;
        this.ownerName = ownerName;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public TreeType tree() {
        return TreeType.from(treeType);
    }

    public int baseX() {
        return (int) Math.floor(x);
    }

    public int baseY() {
        return (int) Math.floor(y);
    }

    public int baseZ() {
        return (int) Math.floor(z);
    }

    public boolean belongs(UUID id) {
        return owner.equals(id) || members.containsKey(id);
    }

    /** Есть ли право. Глава может всё. */
    public boolean has(UUID id, Perm perm) {
        if (owner.equals(id)) return true;
        if (!members.containsKey(id)) return false;
        EnumSet<Perm> set = perms.get(id);
        return set != null && set.contains(perm);
    }

    public EnumSet<Perm> permsOf(UUID id) {
        return perms.computeIfAbsent(id, k -> Perm.defaults());
    }

    /** Квадрат size x size с центром в (x, z) */
    public boolean contains(Location loc, int size) {
        if (loc.getWorld() == null || !loc.getWorld().getName().equals(world)) return false;
        double half = size / 2.0;
        return Math.abs(loc.getX() - x) <= half && Math.abs(loc.getZ() - z) <= half;
    }
}
