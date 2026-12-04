package ru.settlement;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;

import java.time.Duration;
import java.util.*;

/** Нападения на поселения: "нападающие зомби" (50 HP) и иногда скелеты. */
public class RaidManager {

    public record Stage(int zombies, int zombieHp, int skeletons, double mult, String name) {
    }

    private static final List<String> DEFAULT_STAGES = List.of(
            "3:50:0:1.0:Налёт зомби",
            "4:50:0:1.5:Налёт зомби",
            "4:60:2:2.0:Зомби и лучники",
            "5:70:3:3.0:Зомби и лучники",
            "6:80:4:5.0:Осада");

    private static class Raid {
        Stage stage;
        final String key;
        final Set<UUID> raiders = new HashSet<>();
        final Set<UUID> participants = new HashSet<>();
        final Set<UUID> viewers = new HashSet<>();
        int total;
        long endAt;
        BossBar bar;

        Raid(String key) {
            this.key = key;
        }
    }

    private final SettlementPlugin plugin;
    private final Map<String, Raid> raids = new HashMap<>();
    private final NamespacedKey raiderKey;
    private final Random random = new Random();

    public RaidManager(SettlementPlugin plugin) {
        this.plugin = plugin;
        this.raiderKey = new NamespacedKey(plugin, "raider");
    }

    public List<Stage> stages() {
        List<String> raw = plugin.getConfig().isSet("raid.stages")
                ? plugin.getConfig().getStringList("raid.stages") : DEFAULT_STAGES;
        List<Stage> out = new ArrayList<>();
        for (String line : raw) {
            try {
                String[] p = line.split(":", 5);
                out.add(new Stage(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()),
                        Integer.parseInt(p[2].trim()), Double.parseDouble(p[3].trim()), p[4].trim()));
            } catch (Exception e) {
                plugin.getLogger().warning("Неверная строка в raid.stages: " + line);
            }
        }
        if (out.isEmpty()) {
            out.add(new Stage(3, 50, 0, 1.0, "Налёт зомби"));
        }
        return out;
    }

    /** Текущая волна поселения */
    public Stage stage(Settlement s) {
        List<Stage> list = stages();
        return list.get(Math.floorMod(s.raidStage, list.size()));
    }

    public int stageCount() {
        return stages().size();
    }

    public double rewardFor(Settlement s) {
        return plugin.getConfig().getDouble("raid.reward", 50000) * stage(s).mult();
    }

    public static String fmt(long ms) {
        long sec = Math.max(0, ms / 1000);
        return String.format("%d:%02d:%02d", sec / 3600, (sec % 3600) / 60, sec % 60);
    }

    // ---------- состояние ----------

    public boolean isActive(Settlement s) {
        return raids.containsKey(SettlementPlugin.key(s.name));
    }

    public int remaining(Settlement s) {
        Raid r = raids.get(SettlementPlugin.key(s.name));
        return r == null ? 0 : r.raiders.size();
    }

    public String timerLine(Settlement s) {
        long now = System.currentTimeMillis();
        Raid r = raids.get(SettlementPlugin.key(s.name));
        if (r != null) return "&c&lИдёт нападение! &7Осталось врагов: &f" + r.raiders.size();
        if (s.warnedUntil > 0 && now < s.warnedUntil) {
            return "&cНападение через: &f" + fmt(s.warnedUntil - now);
        }
        if (now >= s.nextRaid) return "&7Нападение ждёт защитников...";
        return "&eДо нападения: &f" + fmt(s.nextRaid - now);
    }

    // ---------- главный цикл (раз в секунду) ----------

    public void tick() {
        long now = System.currentTimeMillis();
        for (Settlement s : new ArrayList<>(plugin.allSettlements())) {
            Raid r = raids.get(SettlementPlugin.key(s.name));
            if (r != null) {
                updateRaid(s, r, now);
                continue;
            }
            if (plugin.bosses().isActive(s)) continue;
            if (now < s.nextRaid) continue;

            List<Player> defenders = plugin.onlineMembers(s);
            if (defenders.isEmpty()) {
                s.warnedUntil = 0;
                continue;
            }
            if (s.warnedUntil == 0) {
                long warn = plugin.getConfig().getLong("raid.warning-seconds", 30) * 1000L;
                s.warnedUntil = now + warn;
                for (Player p : defenders) {
                    plugin.msg(p, "&c⚠ Нападение на поселение &e" + s.name + " &cначнётся через &f"
                            + (warn / 1000) + " &cсек! Приготовьтесь!");
                    p.playSound(p.getLocation(), "minecraft:event.raid.horn", 1.0f, 1.0f);
                }
                continue;
            }
            if (now >= s.warnedUntil) startRaid(s);
        }
    }

    // ---------- старт ----------

    public boolean forceStart(Settlement s) {
        if (isActive(s)) return false;
        return startRaid(s);
    }

    private boolean startRaid(Settlement s) {
        World w = Bukkit.getWorld(s.world);
        if (w == null) return false;
        FileConfiguration cfg = plugin.getConfig();

        Raid r = new Raid(SettlementPlugin.key(s.name));
        Stage stage = stage(s);
        r.stage = stage;
        int zombies = Math.max(1, stage.zombies());
        int skeletons = Math.max(0, stage.skeletons());

        int total = zombies + skeletons;
        int half = plugin.sizeOf(s) / 2;
        double radius = Math.max(4, Math.min(half - 1, 14));
        double start = random.nextDouble() * Math.PI * 2;

        for (int i = 0; i < total; i++) {
            double a = start + i * (Math.PI * 2 / total);
            double x = s.x + Math.cos(a) * radius;
            double z = s.z + Math.sin(a) * radius;
            int bx = (int) Math.floor(x);
            int bz = (int) Math.floor(z);
            w.getChunkAt(bx >> 4, bz >> 4);
            int y = Tree.groundY(w, bx, bz, s.baseY(), 8, 8);
            if (y == Integer.MIN_VALUE) y = s.baseY() + 1;
            Location loc = new Location(w, x, y, z);

            Entity spawned = i < zombies ? spawnZombie(loc, s, stage.zombieHp()) : spawnSkeleton(loc, s);
            if (spawned != null) r.raiders.add(spawned.getUniqueId());
        }
        if (r.raiders.isEmpty()) return false;

        r.total = r.raiders.size();
        r.endAt = System.currentTimeMillis() + cfg.getLong("raid.duration-minutes", 10) * 60_000L;
        r.bar = BossBar.bossBar(Component.text("⚔ " + stage.name(), NamedTextColor.RED),
                1.0f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        raids.put(r.key, r);
        s.warnedUntil = 0;

        for (Player p : plugin.onlineMembers(s)) {
            p.showTitle(Title.title(
                    Component.text("⚔ Нападение!", NamedTextColor.RED),
                    Component.text("Защитите поселение " + s.name, NamedTextColor.GRAY),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofMillis(600))));
            plugin.msg(p, "&c⚔ Нападение, волна &f" + (Math.floorMod(s.raidStage, stageCount()) + 1) + "&c/&f"
                    + stageCount() + "&c: &e" + stage.name() + "&c! Победите врагов и получите &6"
                    + plugin.money(rewardFor(s)) + "&c.");
            p.playSound(p.getLocation(), "minecraft:event.raid.horn", 1.0f, 1.0f);
        }
        return true;
    }

    private Entity spawnZombie(Location loc, Settlement s, double hp) {
        return loc.getWorld().spawn(loc, Zombie.class, z -> {
            z.setBaby(false);
            setupCommon(z, s, "Нападающий зомби", hp);
            EntityEquipment eq = z.getEquipment();
            equipArmor(eq);
        });
    }

    private Entity spawnSkeleton(Location loc, Settlement s) {
        return loc.getWorld().spawn(loc, Skeleton.class, sk -> {
            setupCommon(sk, s, "Нападающий скелет", 0);
            EntityEquipment eq = sk.getEquipment();
            equipArmor(eq);
            eq.setItemInMainHand(new ItemStack(Material.BOW));
            eq.setItemInMainHandDropChance(0f);
        });
    }

    private void setupCommon(LivingEntity e, Settlement s, String name, double health) {
        e.customName(Component.text(name, NamedTextColor.DARK_RED));
        e.setCustomNameVisible(true);
        e.setRemoveWhenFarAway(false);
        e.setPersistent(true);
        e.setCanPickupItems(false);
        e.setGlowing(true);
        if (health > 0) {
            AttributeInstance hp = e.getAttribute(Attribute.MAX_HEALTH);
            if (hp != null) {
                hp.setBaseValue(health);
                e.setHealth(health);
            }
        }
        AttributeInstance fr = e.getAttribute(Attribute.FOLLOW_RANGE);
        if (fr != null) fr.setBaseValue(64);
        e.getPersistentDataContainer().set(raiderKey, PersistentDataType.STRING, SettlementPlugin.key(s.name));
    }

    /** Уникальный вид: тёмно-фиолетовая броня + свечение */
    private void equipArmor(EntityEquipment eq) {
        if (eq == null) return;
        eq.setHelmet(armor(Material.LEATHER_HELMET, 0x5B1A8B));
        eq.setChestplate(armor(Material.LEATHER_CHESTPLATE, 0x5B1A8B));
        eq.setLeggings(armor(Material.LEATHER_LEGGINGS, 0x2E0A4A));
        eq.setBoots(armor(Material.LEATHER_BOOTS, 0x2E0A4A));
        eq.setHelmetDropChance(0f);
        eq.setChestplateDropChance(0f);
        eq.setLeggingsDropChance(0f);
        eq.setBootsDropChance(0f);
    }

    private ItemStack armor(Material m, int rgb) {
        ItemStack it = new ItemStack(m);
        LeatherArmorMeta meta = (LeatherArmorMeta) it.getItemMeta();
        meta.setColor(Color.fromRGB(rgb));
        meta.setUnbreakable(true);
        it.setItemMeta(meta);
        return it;
    }

    // ---------- ход нападения ----------

    private void updateRaid(Settlement s, Raid r, long now) {
        if (r.raiders.isEmpty()) {
            end(s, r, true);
            return;
        }
        if (now >= r.endAt) {
            end(s, r, false);
            return;
        }

        r.bar.progress(Math.max(0f, Math.min(1f, r.raiders.size() / (float) r.total)));
        r.bar.name(Component.text("⚔ " + r.stage.name() + " — осталось врагов: " + r.raiders.size(),
                NamedTextColor.RED));
        for (Player p : plugin.onlineMembers(s)) {
            if (r.viewers.add(p.getUniqueId())) p.showBossBar(r.bar);
        }

        for (UUID id : r.raiders) {
            Entity en = Bukkit.getEntity(id);
            if (!(en instanceof Mob mob)) continue;
            LivingEntity t = mob.getTarget();
            if (t == null || t.isDead() || !(t instanceof Player pl) || !s.belongs(pl.getUniqueId())) {
                Player near = nearestMember(s, mob.getLocation());
                if (near != null) mob.setTarget(near);
            }
        }
    }

    private Player nearestMember(Settlement s, Location from) {
        Player best = null;
        double bestDist = Double.MAX_VALUE;
        for (Player p : plugin.onlineMembers(s)) {
            if (p.getWorld() != from.getWorld() || p.isDead()) continue;
            double d = p.getLocation().distanceSquared(from);
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    private void end(Settlement s, Raid r, boolean success) {
        raids.remove(r.key);
        for (UUID id : r.viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.hideBossBar(r.bar);
        }
        for (UUID id : r.raiders) {
            Entity en = Bukkit.getEntity(id);
            if (en != null) en.remove();
        }
        FileConfiguration cfg = plugin.getConfig();
        s.nextRaid = System.currentTimeMillis() + cfg.getLong("raid.interval-minutes", 90) * 60_000L;
        s.warnedUntil = 0;
        double reward = cfg.getDouble("raid.reward", 50000) * (r.stage == null ? 1.0 : r.stage.mult());
        // следующая волна; после последней всё начинается сначала
        s.raidStage = (Math.floorMod(s.raidStage, stageCount()) + 1) % stageCount();

        if (success) {
            s.raidsWon++;
            plugin.celebrate(s);
            for (UUID id : r.participants) {
                OfflinePlayer op = Bukkit.getOfflinePlayer(id);
                plugin.economy().depositPlayer(op, reward);
                Player online = op.getPlayer();
                if (online != null) {
                    plugin.msg(online, "&a⚔ Нападение отбито! Ваша награда: &6" + plugin.money(reward));
                }
            }
            for (Player p : plugin.onlineMembers(s)) {
                if (!r.participants.contains(p.getUniqueId())) {
                    plugin.msg(p, "&a⚔ Нападение на поселение отбито! &7(награду получают те, кто бился с врагами)");
                }
            }
        } else {
            for (Player p : plugin.onlineMembers(s)) {
                plugin.msg(p, "&7Нападающие ушли, а поселение выстояло. Награды нет — в следующий раз бейте их!");
            }
        }
        plugin.saveNow();
    }

    /** Убрать нападение (например, при удалении поселения) */
    public void stop(Settlement s) {
        Raid r = raids.remove(SettlementPlugin.key(s.name));
        if (r == null) return;
        for (UUID id : r.viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.hideBossBar(r.bar);
        }
        for (UUID id : r.raiders) {
            Entity en = Bukkit.getEntity(id);
            if (en != null) en.remove();
        }
    }

    public void shutdown() {
        for (Raid r : new ArrayList<>(raids.values())) {
            for (UUID id : r.viewers) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) p.hideBossBar(r.bar);
            }
            for (UUID id : r.raiders) {
                Entity en = Bukkit.getEntity(id);
                if (en != null) en.remove();
            }
        }
        raids.clear();
    }

    // ---------- события ----------

    private String raiderOf(Entity e) {
        return e.getPersistentDataContainer().get(raiderKey, PersistentDataType.STRING);
    }

    public void onDeath(EntityDeathEvent e) {
        String key = raiderOf(e.getEntity());
        if (key == null) return;
        Raid r = raids.get(key);
        if (r != null) r.raiders.remove(e.getEntity().getUniqueId());
        e.setDroppedExp(15);
    }

    public void onDamage(EntityDamageByEntityEvent e) {
        String key = raiderOf(e.getEntity());
        if (key == null) return;
        Raid r = raids.get(key);
        Settlement s = plugin.getSettlement(key);
        if (r == null || s == null) return;

        Player damager = null;
        Entity d = e.getDamager();
        if (d instanceof Player p) {
            damager = p;
        } else if (d instanceof Projectile pr && pr.getShooter() instanceof Player sp) {
            damager = sp;
        }
        if (damager != null && s.belongs(damager.getUniqueId())) {
            r.participants.add(damager.getUniqueId());
        }
    }

    /** Убирает "потерянных" нападающих (после рестарта или выгрузки чанков) */
    public void cleanStale(Entity en) {
        if (raiderOf(en) == null) return;
        for (Raid r : raids.values()) {
            if (r.raiders.contains(en.getUniqueId())) return;
        }
        Bukkit.getScheduler().runTask(plugin, en::remove);
    }
}
