package ru.settlement;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.*;

/**
 * Боссы 9 -> 10 уровня. При вызове появляется случайный из 5.
 * Это ванильные мобы, увеличенные в размере (со своей родной анимацией ходьбы),
 * у каждого по 3 уникальные способности с «предупреждением» — можно увернуться.
 */
public class BossManager {

    private static class Fight {
        final String key;
        BossType type;
        UUID boss;
        final Set<UUID> minions = new HashSet<>();
        final Set<UUID> participants = new HashSet<>();
        final Set<UUID> viewers = new HashSet<>();
        long endAt;
        final long[] next = new long[3];
        boolean phase2;
        BossBar bar;

        Fight(String key) {
            this.key = key;
        }
    }

    private final SettlementPlugin plugin;
    private final Map<String, Fight> fights = new HashMap<>();
    private final NamespacedKey bossKey;
    private final NamespacedKey minionKey;
    private final Random random = new Random();

    public BossManager(SettlementPlugin plugin) {
        this.plugin = plugin;
        this.bossKey = new NamespacedKey(plugin, "boss");
        this.minionKey = new NamespacedKey(plugin, "boss_minion");
    }

    public boolean isActive(Settlement s) {
        return fights.containsKey(SettlementPlugin.key(s.name));
    }

    // ---------- старт ----------

    public boolean start(Settlement s) {
        World w = Bukkit.getWorld(s.world);
        if (w == null) return false;

        BossType[] all = BossType.values();
        BossType type = all[random.nextInt(all.length)];

        double a = random.nextDouble() * Math.PI * 2;
        double x = s.x + Math.cos(a) * 8;
        double z = s.z + Math.sin(a) * 8;
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        w.getChunkAt(bx >> 4, bz >> 4);
        int y = Tree.groundY(w, bx, bz, s.baseY(), 8, 8);
        if (y == Integer.MIN_VALUE) y = s.baseY() + 1;
        Location loc = new Location(w, x, y, z);

        Entity spawned = w.spawnEntity(loc, type.entity);
        if (!(spawned instanceof LivingEntity boss)) {
            spawned.remove();
            return false;
        }
        setupBoss(boss, s, type);

        Fight f = new Fight(SettlementPlugin.key(s.name));
        f.type = type;
        f.boss = boss.getUniqueId();
        long now = System.currentTimeMillis();
        f.endAt = now + plugin.getConfig().getLong("boss.duration-minutes", 15) * 60_000L;
        for (int i = 0; i < 3; i++) f.next[i] = now + 6_000L + i * 4_000L;
        f.bar = BossBar.bossBar(Component.text("☠ " + type.title, NamedTextColor.DARK_RED),
                1.0f, type.barColor, BossBar.Overlay.NOTCHED_10);
        fights.put(f.key, f);

        for (Player p : plugin.onlineMembers(s)) {
            p.showTitle(Title.title(
                    Component.text("☠ БОСС", NamedTextColor.DARK_RED),
                    Component.text(type.title, NamedTextColor.GRAY),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(2), Duration.ofMillis(500))));
            plugin.msg(p, "&4☠ Появился босс: &l" + type.title + "&r&4! Способности: &c"
                    + String.join("&4, &c", type.attacks) + "&4.");
            plugin.msg(p, "&7Победите его, и поселение достигнет " + plugin.maxLevel() + " уровня.");
            p.playSound(p.getLocation(), "minecraft:entity.wither.spawn", 1.0f, 1.0f);
        }
        return true;
    }

    private void attr(LivingEntity e, Attribute a, double value) {
        AttributeInstance inst = e.getAttribute(a);
        if (inst != null) inst.setBaseValue(value);
    }

    private void setupBoss(LivingEntity b, Settlement s, BossType type) {
        double hp = plugin.getConfig().getDouble("boss.health", 400) * type.hpMult;
        b.customName(Component.text(type.title, NamedTextColor.DARK_RED, TextDecoration.BOLD));
        b.setCustomNameVisible(true);
        b.setRemoveWhenFarAway(false);
        b.setPersistent(true);
        b.setCanPickupItems(false);
        b.setGlowing(true);
        attr(b, Attribute.MAX_HEALTH, hp);
        b.setHealth(hp);
        attr(b, Attribute.SCALE, type.scale);
        attr(b, Attribute.ATTACK_DAMAGE, type.damage);
        attr(b, Attribute.KNOCKBACK_RESISTANCE, 0.8);
        attr(b, Attribute.FOLLOW_RANGE, 64);
        attr(b, Attribute.MOVEMENT_SPEED, type.speed);

        if (b instanceof WitherSkeleton) {
            EntityEquipment eq = b.getEquipment();
            if (eq != null) {
                eq.setHelmet(new ItemStack(Material.NETHERITE_HELMET));
                eq.setChestplate(new ItemStack(Material.NETHERITE_CHESTPLATE));
                eq.setLeggings(new ItemStack(Material.NETHERITE_LEGGINGS));
                eq.setBoots(new ItemStack(Material.NETHERITE_BOOTS));
                eq.setItemInMainHand(new ItemStack(Material.NETHERITE_SWORD));
                eq.setHelmetDropChance(0f);
                eq.setChestplateDropChance(0f);
                eq.setLeggingsDropChance(0f);
                eq.setBootsDropChance(0f);
                eq.setItemInMainHandDropChance(0f);
            }
        }
        b.getPersistentDataContainer().set(bossKey, PersistentDataType.STRING, SettlementPlugin.key(s.name));
    }

    // ---------- ход боя (раз в секунду) ----------

    public void tick() {
        long now = System.currentTimeMillis();
        for (Fight f : new ArrayList<>(fights.values())) {
            Settlement s = plugin.getSettlement(f.key);
            if (s == null) {
                stopFight(f);
                continue;
            }
            if (now >= f.endAt) {
                end(s, f, false);
                continue;
            }
            Entity en = Bukkit.getEntity(f.boss);
            if (!(en instanceof LivingEntity boss) || boss.isDead()) continue;

            double max = 1;
            AttributeInstance mh = boss.getAttribute(Attribute.MAX_HEALTH);
            if (mh != null) max = mh.getValue();
            f.bar.progress((float) Math.max(0, Math.min(1, boss.getHealth() / max)));
            for (Player p : plugin.onlineMembers(s)) {
                if (f.viewers.add(p.getUniqueId())) p.showBossBar(f.bar);
            }

            if (!f.phase2 && boss.getHealth() < max * 0.5) {
                f.phase2 = true;
                attr(boss, Attribute.MOVEMENT_SPEED, f.type.speed * 1.2);
                for (Player p : plugin.onlineMembers(s)) {
                    plugin.msg(p, "&4☠ " + f.type.title + " впадает в ярость! Способности чаще!");
                }
            }

            if (boss instanceof Mob mob) {
                LivingEntity t = mob.getTarget();
                if (t == null || t.isDead() || !(t instanceof Player pl) || !s.belongs(pl.getUniqueId())) {
                    Player near = nearestMember(s, boss.getLocation());
                    if (near != null) mob.setTarget(near);
                }
            }

            // одна способность за секунду
            for (int i = 0; i < 3; i++) {
                if (now >= f.next[i]) {
                    cast(i, f, s, boss);
                    long iv = f.type.intervals[i] * 1000L;
                    if (f.phase2) iv = iv * 7 / 10;
                    f.next[i] = now + iv + random.nextInt(2000);
                    break;
                }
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

    // ---------- помощники для способностей ----------

    private List<Player> victims(LivingEntity boss, double r) {
        List<Player> out = new ArrayList<>();
        Location c = boss.getLocation();
        for (Player p : boss.getWorld().getPlayers()) {
            if (p.isDead()) continue;
            GameMode gm = p.getGameMode();
            if (gm != GameMode.SURVIVAL && gm != GameMode.ADVENTURE) continue;
            if (p.getLocation().distanceSquared(c) <= r * r) out.add(p);
        }
        return out;
    }

    private Player randomVictim(LivingEntity boss, double r) {
        List<Player> list = victims(boss, r);
        return list.isEmpty() ? null : list.get(random.nextInt(list.size()));
    }

    private void ring(Location c, double r, Particle part) {
        World w = c.getWorld();
        for (int i = 0; i < 32; i++) {
            double a = i * Math.PI * 2 / 32;
            w.spawnParticle(part, c.getX() + Math.cos(a) * r, c.getY() + 0.2, c.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0);
        }
    }

    private void areaDamage(Location c, double r, double dmg, LivingEntity src, double knock) {
        for (Player p : c.getWorld().getPlayers()) {
            if (p.isDead()) continue;
            GameMode gm = p.getGameMode();
            if (gm != GameMode.SURVIVAL && gm != GameMode.ADVENTURE) continue;
            if (p.getLocation().distanceSquared(c) > r * r) continue;
            p.damage(dmg, src);
            if (knock > 0) {
                Vector away = p.getLocation().toVector().subtract(c.toVector());
                away.setY(0);
                if (away.lengthSquared() > 0) away.normalize();
                p.setVelocity(away.multiply(knock).setY(0.55));
            }
        }
    }

    private void later(long ticks, Runnable r) {
        Bukkit.getScheduler().runTaskLater(plugin, r, ticks);
    }

    private void spawnMinion(Fight f, Location loc, EntityType type, double hp, String name) {
        Entity e = loc.getWorld().spawnEntity(loc, type);
        if (!(e instanceof LivingEntity le)) {
            e.remove();
            return;
        }
        le.customName(Component.text(name, NamedTextColor.DARK_PURPLE));
        le.setCustomNameVisible(true);
        le.setRemoveWhenFarAway(false);
        le.setPersistent(true);
        le.setCanPickupItems(false);
        attr(le, Attribute.MAX_HEALTH, hp);
        le.setHealth(hp);
        attr(le, Attribute.FOLLOW_RANGE, 64);
        le.getPersistentDataContainer().set(minionKey, PersistentDataType.STRING, f.key);
        f.minions.add(le.getUniqueId());
    }

    private void swarm(Fight f, LivingEntity boss, EntityType type, int count, double hp, String name) {
        f.minions.removeIf(id -> {
            Entity e = Bukkit.getEntity(id);
            return e == null || e.isDead();
        });
        if (f.minions.size() >= 8) return;
        Location base = boss.getLocation();
        for (int i = 0; i < count; i++) {
            double a = random.nextDouble() * Math.PI * 2;
            Location sp = base.clone().add(Math.cos(a) * 3, 0, Math.sin(a) * 3);
            int y = Tree.groundY(base.getWorld(), sp.getBlockX(), sp.getBlockZ(), base.getBlockY(), 4, 4);
            if (y != Integer.MIN_VALUE) sp.setY(y);
            spawnMinion(f, sp, type, hp, name);
        }
        base.getWorld().playSound(base, "minecraft:entity.evoker.prepare_summon", 1.2f, 0.8f);
    }

    // ---------- способности ----------

    private void cast(int idx, Fight f, Settlement s, LivingEntity boss) {
        Component msg = Component.text("☠ " + f.type.title + ": " + f.type.attacks[idx] + "!", NamedTextColor.RED);
        for (Player m : plugin.onlineMembers(s)) m.sendActionBar(msg);
        switch (f.type) {
            case RUINS -> ruins(idx, f, boss);
            case SPIDER -> spider(idx, f, boss);
            case BLAZE -> blaze(idx, boss);
            case GOLEM -> golem(idx, boss);
            case ENDER -> ender(idx, f, boss);
        }
    }

    /** Хранитель Руин: удар по земле / призыв слуг / иссушающий взгляд */
    private void ruins(int idx, Fight f, LivingEntity boss) {
        switch (idx) {
            case 0 -> {
                Location c = boss.getLocation();
                ring(c, 7, Particle.CRIT);
                later(15, () -> {
                    if (!boss.isValid()) return;
                    Location at = boss.getLocation();
                    areaDamage(at, 7, 8, boss, 1.1);
                    at.getWorld().spawnParticle(Particle.CLOUD, at, 60, 3, 0.2, 3, 0.05);
                    at.getWorld().playSound(at, "minecraft:entity.generic.explode", 1.5f, 0.7f);
                });
            }
            case 1 -> swarm(f, boss, EntityType.ZOMBIE, 2, 30, "Слуга Хранителя");
            default -> {
                for (Player p : victims(boss, 16)) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 100, 1));
                    p.getWorld().spawnParticle(Particle.CRIT, p.getLocation().add(0, 1, 0), 20, 0.4, 0.6, 0.4, 0.1);
                }
                boss.getWorld().playSound(boss.getLocation(), "minecraft:entity.wither.ambient", 1.5f, 0.6f);
            }
        }
    }

    /** Королева Пауков: свирепый прыжок / ядовитое облако / паучий рой */
    private void spider(int idx, Fight f, LivingEntity boss) {
        switch (idx) {
            case 0 -> {
                Player t = randomVictim(boss, 25);
                if (t == null) return;
                Vector dir = t.getLocation().toVector().subtract(boss.getLocation().toVector());
                dir.setY(0);
                if (dir.lengthSquared() == 0) return;
                boss.setVelocity(dir.normalize().multiply(1.5).setY(0.9));
                later(20, () -> {
                    if (!boss.isValid()) return;
                    Location at = boss.getLocation();
                    areaDamage(at, 4.5, 8, boss, 0.8);
                    for (Player p : victims(boss, 4.5)) {
                        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
                    }
                    at.getWorld().spawnParticle(Particle.CLOUD, at, 40, 2, 0.2, 2, 0.05);
                    at.getWorld().playSound(at, "minecraft:entity.generic.explode", 1.2f, 0.9f);
                });
            }
            case 1 -> {
                Location c = boss.getLocation();
                ring(c, 9, Particle.CLOUD);
                for (Player p : victims(boss, 9)) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 120, 1));
                }
                c.getWorld().spawnParticle(Particle.CLOUD, c.clone().add(0, 1, 0), 80, 4, 1, 4, 0.02);
                c.getWorld().playSound(c, "minecraft:entity.spider.ambient", 1.5f, 0.5f);
            }
            default -> swarm(f, boss, EntityType.CAVE_SPIDER, 4, 12, "Паучонок");
        }
    }

    /** Огненный Владыка: огненный дождь / огненное кольцо / метеор */
    private void blaze(int idx, LivingEntity boss) {
        switch (idx) {
            case 0 -> {
                List<Player> list = victims(boss, 30);
                Collections.shuffle(list);
                for (int i = 0; i < Math.min(4, list.size()); i++) {
                    Location target = list.get(i).getLocation().clone();
                    ring(target, 2.5, Particle.FLAME);
                    later(25, () -> {
                        target.getWorld().spawnParticle(Particle.FLAME, target, 50, 1.2, 0.5, 1.2, 0.05);
                        target.getWorld().playSound(target, "minecraft:entity.generic.explode", 1f, 1.3f);
                        for (Player p : target.getWorld().getPlayers()) {
                            if (p.isDead() || p.getLocation().distanceSquared(target) > 6.25) continue;
                            p.damage(7, boss);
                            p.setFireTicks(60);
                        }
                    });
                }
            }
            case 1 -> {
                Location c = boss.getLocation();
                ring(c, 7, Particle.FLAME);
                for (Player p : victims(boss, 7)) {
                    p.damage(6, boss);
                    p.setFireTicks(100);
                    Vector away = p.getLocation().toVector().subtract(c.toVector());
                    away.setY(0);
                    if (away.lengthSquared() > 0) away.normalize();
                    p.setVelocity(away.multiply(1.0).setY(0.5));
                }
                c.getWorld().playSound(c, "minecraft:entity.blaze.shoot", 1.5f, 0.6f);
            }
            default -> {
                Player t = randomVictim(boss, 30);
                if (t == null) return;
                Location target = t.getLocation().clone();
                ring(target, 4, Particle.FLAME);
                boss.getWorld().playSound(boss.getLocation(), "minecraft:entity.blaze.shoot", 2f, 0.5f);
                later(30, () -> {
                    target.getWorld().spawnParticle(Particle.FLAME, target, 120, 2, 1, 2, 0.1);
                    target.getWorld().playSound(target, "minecraft:entity.generic.explode", 2f, 0.6f);
                    for (Player p : target.getWorld().getPlayers()) {
                        if (p.isDead() || p.getLocation().distanceSquared(target) > 16) continue;
                        p.damage(14, boss);
                        p.setFireTicks(100);
                    }
                });
            }
        }
    }

    /** Ледяной Голем: ледяная волна / град / ледяной покров */
    private void golem(int idx, LivingEntity boss) {
        switch (idx) {
            case 0 -> {
                Location c = boss.getLocation();
                ring(c, 10, Particle.SNOWFLAKE);
                for (Player p : victims(boss, 10)) {
                    p.damage(5, boss);
                    p.setFreezeTicks(220);
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 1));
                    Vector away = p.getLocation().toVector().subtract(c.toVector());
                    away.setY(0);
                    if (away.lengthSquared() > 0) away.normalize();
                    p.setVelocity(away.multiply(0.9).setY(0.4));
                }
                c.getWorld().playSound(c, "minecraft:block.glass.break", 2f, 0.6f);
            }
            case 1 -> {
                List<Player> list = victims(boss, 20);
                if (list.isEmpty()) return;
                for (int i = 0; i < 6; i++) {
                    Player base = list.get(random.nextInt(list.size()));
                    Location target = base.getLocation().clone().add(random.nextInt(9) - 4, 0, random.nextInt(9) - 4);
                    ring(target, 2.2, Particle.SNOWFLAKE);
                    later(20, () -> {
                        target.getWorld().spawnParticle(Particle.SNOWFLAKE, target, 40, 1, 0.5, 1, 0.05);
                        target.getWorld().playSound(target, "minecraft:block.glass.break", 1f, 1.2f);
                        for (Player p : target.getWorld().getPlayers()) {
                            if (p.isDead() || p.getLocation().distanceSquared(target) > 4.84) continue;
                            p.damage(8, boss);
                        }
                    });
                }
            }
            default -> {
                boss.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 100, 2));
                AttributeInstance mh = boss.getAttribute(Attribute.MAX_HEALTH);
                double max = mh == null ? 100 : mh.getValue();
                boss.setHealth(Math.min(max, boss.getHealth() + max * 0.05));
                boss.getWorld().spawnParticle(Particle.SNOWFLAKE, boss.getLocation().add(0, 1.5, 0), 60, 1, 1.5, 1, 0.05);
                boss.getWorld().playSound(boss.getLocation(), "minecraft:block.beacon.activate", 1.5f, 1.5f);
            }
        }
    }

    /** Эндер-Владыка: теневой шаг / тьма / рой эндермитов */
    private void ender(int idx, Fight f, LivingEntity boss) {
        switch (idx) {
            case 0 -> {
                Player t = randomVictim(boss, 30);
                if (t == null) return;
                Location tl = t.getLocation();
                Vector back = tl.getDirection().setY(0);
                if (back.lengthSquared() > 0) back.normalize();
                Location to = tl.clone().subtract(back.multiply(2));
                boss.getWorld().spawnParticle(Particle.PORTAL, boss.getLocation(), 60, 1, 2, 1, 0.5);
                boss.teleport(to);
                to.getWorld().playSound(to, "minecraft:entity.enderman.teleport", 1.5f, 0.7f);
                ring(to, 4, Particle.PORTAL);
                later(12, () -> {
                    if (!boss.isValid()) return;
                    areaDamage(boss.getLocation(), 4, 7, boss, 1.0);
                });
            }
            case 1 -> {
                for (Player p : victims(boss, 18)) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 70, 0));
                    p.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 100, 0));
                }
                boss.getWorld().spawnParticle(Particle.PORTAL, boss.getLocation().add(0, 2, 0), 150, 4, 3, 4, 0.5);
                boss.getWorld().playSound(boss.getLocation(), "minecraft:entity.enderman.scream", 1.5f, 0.5f);
            }
            default -> swarm(f, boss, EntityType.ENDERMITE, 3, 10, "Эндермит тьмы");
        }
    }

    // ---------- конец боя ----------

    private void hideBar(Fight f) {
        for (UUID id : f.viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.hideBossBar(f.bar);
        }
    }

    private void removeEntities(Fight f) {
        Entity b = Bukkit.getEntity(f.boss);
        if (b != null) b.remove();
        for (UUID id : f.minions) {
            Entity m = Bukkit.getEntity(id);
            if (m != null) m.remove();
        }
    }

    private void stopFight(Fight f) {
        fights.remove(f.key);
        hideBar(f);
        removeEntities(f);
    }

    private void end(Settlement s, Fight f, boolean win) {
        fights.remove(f.key);
        hideBar(f);
        removeEntities(f);
        long now = System.currentTimeMillis();
        s.nextRaid = Math.max(s.nextRaid, now + 5 * 60_000L);
        s.warnedUntil = 0;

        if (!win) {
            for (Player p : plugin.onlineMembers(s)) {
                plugin.msg(p, "&7" + f.type.title + " исчез. Задания выполнены — можно вызвать нового босса кнопкой «УЛУЧШИТЬ».");
            }
            return;
        }

        s.level = plugin.maxLevel();
        double reward = plugin.getConfig().getDouble("boss.reward", 250000);
        for (UUID id : f.participants) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(id);
            plugin.economy().depositPlayer(op, reward);
            Player online = op.getPlayer();
            if (online != null) {
                plugin.uniques().give(online, plugin.uniques().create(UniqueItem.BOSS_HEART));
                plugin.msg(online, "&6Награда за босса: &e" + plugin.money(reward) + " &6и &eСердце Хранителя&6!");
            }
        }
        int size = plugin.sizeOf(s);
        for (Player p : plugin.onlineMembers(s)) {
            p.showTitle(Title.title(
                    Component.text("★ Победа!", NamedTextColor.GOLD),
                    Component.text("Поселение: " + s.level + " уровень (" + size + "×" + size + ")", NamedTextColor.YELLOW)));
            plugin.msg(p, "&6★ " + f.type.title + " повержен! Поселение &e" + s.name + " &6достигло максимального уровня!");
            p.playSound(p.getLocation(), "minecraft:ui.toast.challenge_complete", 1.0f, 1.0f);
        }
        plugin.celebrate(s);
        plugin.fences().rebuild(s);
        plugin.saveNow();
    }

    public void stop(Settlement s) {
        Fight f = fights.get(SettlementPlugin.key(s.name));
        if (f != null) stopFight(f);
    }

    public void shutdown() {
        for (Fight f : new ArrayList<>(fights.values())) stopFight(f);
    }

    // ---------- события ----------

    public void onDeath(EntityDeathEvent e) {
        LivingEntity dead = e.getEntity();
        String bossOf = dead.getPersistentDataContainer().get(bossKey, PersistentDataType.STRING);
        if (bossOf != null) {
            e.getDrops().clear();
            e.setDroppedExp(500);
            Fight f = fights.get(bossOf);
            Settlement s = plugin.getSettlement(bossOf);
            if (f != null && s != null && f.boss.equals(dead.getUniqueId())) end(s, f, true);
            return;
        }
        String minionOf = dead.getPersistentDataContainer().get(minionKey, PersistentDataType.STRING);
        if (minionOf != null) {
            Fight f = fights.get(minionOf);
            if (f != null) f.minions.remove(dead.getUniqueId());
        }
    }

    public void onDamage(EntityDamageByEntityEvent e) {
        String bossOf = e.getEntity().getPersistentDataContainer().get(bossKey, PersistentDataType.STRING);
        if (bossOf == null) return;
        Fight f = fights.get(bossOf);
        Settlement s = plugin.getSettlement(bossOf);
        if (f == null || s == null) return;

        Player damager = null;
        Entity d = e.getDamager();
        if (d instanceof Player p) {
            damager = p;
        } else if (d instanceof Projectile pr && pr.getShooter() instanceof Player sp) {
            damager = sp;
        }
        if (damager != null && s.belongs(damager.getUniqueId())) f.participants.add(damager.getUniqueId());
    }

    /** Убирает босса и слуг, оставшихся после рестарта */
    public void cleanStale(Entity en) {
        boolean isBoss = en.getPersistentDataContainer().has(bossKey, PersistentDataType.STRING);
        boolean isMinion = en.getPersistentDataContainer().has(minionKey, PersistentDataType.STRING);
        if (!isBoss && !isMinion) return;
        for (Fight f : fights.values()) {
            if (f.boss.equals(en.getUniqueId()) || f.minions.contains(en.getUniqueId())) return;
        }
        Bukkit.getScheduler().runTask(plugin, en::remove);
    }
}
