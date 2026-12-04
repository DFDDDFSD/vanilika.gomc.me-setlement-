package ru.settlement;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.block.Action;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Создание, продажа и способности уникальных предметов */
public class UniqueItems implements Listener {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final Map<Material, Material> SMELT = new EnumMap<>(Material.class);

    static {
        SMELT.put(Material.RAW_IRON, Material.IRON_INGOT);
        SMELT.put(Material.RAW_GOLD, Material.GOLD_INGOT);
        SMELT.put(Material.RAW_COPPER, Material.COPPER_INGOT);
        SMELT.put(Material.COBBLESTONE, Material.STONE);
        SMELT.put(Material.COBBLED_DEEPSLATE, Material.DEEPSLATE);
        SMELT.put(Material.SAND, Material.GLASS);
        SMELT.put(Material.RED_SAND, Material.GLASS);
        SMELT.put(Material.ANCIENT_DEBRIS, Material.NETHERITE_SCRAP);
        SMELT.put(Material.NETHERRACK, Material.NETHER_BRICK);
    }

    private final SettlementPlugin plugin;
    private final NamespacedKey key;
    private final Random random = new Random();
    private final Map<String, Long> cooldowns = new HashMap<>();

    public UniqueItems(SettlementPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "unique");
    }

    // ---------- предмет ----------

    public ItemStack create(UniqueItem u) {
        ItemStack it = new ItemStack(u.material);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Component.text(u.title, NamedTextColor.GOLD, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        for (String l : u.lore) lore.add(LEGACY.deserialize(l).decoration(TextDecoration.ITALIC, false));
        lore.add(Component.empty());
        lore.add(LEGACY.deserialize("&8Уникальный предмет Vanilika").decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        meta.setEnchantmentGlintOverride(true);
        if (u.unbreakable) meta.setUnbreakable(true);
        if (meta instanceof LeatherArmorMeta lm) lm.setColor(Color.WHITE);
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, u.name());
        it.setItemMeta(meta);
        return it;
    }

    public UniqueItem read(ItemStack st) {
        if (st == null || st.getType().isAir() || !st.hasItemMeta()) return null;
        String id = st.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (id == null) return null;
        try {
            return UniqueItem.valueOf(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public double price(UniqueItem u) {
        return plugin.getConfig().getDouble("shop.prices." + u.name(), u.price);
    }

    public void give(Player p, ItemStack it) {
        Map<Integer, ItemStack> rest = p.getInventory().addItem(it);
        for (ItemStack r : rest.values()) p.getWorld().dropItemNaturally(p.getLocation(), r);
    }

    public void buy(Player p, UniqueItem u) {
        double price = price(u);
        Economy eco = plugin.economy();
        if (price <= 0) return;
        if (!eco.has(p, price)) {
            plugin.msg(p, "&cНедостаточно денег. Нужно: &e" + plugin.money(price)
                    + "&c, у вас: &e" + plugin.money(eco.getBalance(p)));
            return;
        }
        EconomyResponse r = eco.withdrawPlayer(p, price);
        if (!r.transactionSuccess()) {
            plugin.msg(p, "&cНе удалось списать деньги: " + r.errorMessage);
            return;
        }
        give(p, create(u));
        plugin.msg(p, "&aВы купили &6" + u.title + " &aза &e" + plugin.money(price) + "&a.");
    }

    // ---------- перезарядка ----------

    /** true — ещё перезаряжается (игроку сообщили) */
    private boolean cooling(Player p, UniqueItem u, long ms) {
        String k = p.getUniqueId() + ":" + u.name();
        long now = System.currentTimeMillis();
        Long until = cooldowns.get(k);
        if (until != null && now < until) {
            plugin.msg(p, "&cПерезарядка: &f" + ((until - now) / 1000 + 1) + " &cсек.");
            return true;
        }
        cooldowns.put(k, now + ms);
        return false;
    }

    private boolean ready(Player p, UniqueItem u, long ms) {
        String k = p.getUniqueId() + ":" + u.name();
        Long until = cooldowns.get(k);
        if (until != null && System.currentTimeMillis() < until) return false;
        cooldowns.put(k, System.currentTimeMillis() + ms);
        return true;
    }

    private double maxHealth(LivingEntity e) {
        AttributeInstance a = e.getAttribute(Attribute.MAX_HEALTH);
        return a == null ? 20 : a.getValue();
    }

    // ---------- Меч Грозы ----------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onThunder(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p)) return;
        if (read(p.getInventory().getItemInMainHand()) != UniqueItem.THUNDER_BLADE) return;
        if (random.nextDouble() < 0.20) {
            Location loc = e.getEntity().getLocation();
            loc.getWorld().strikeLightningEffect(loc);
            e.setDamage(e.getDamage() + 4);
        }
    }

    // ---------- Клинок Вампира ----------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVampire(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p)) return;
        if (read(p.getInventory().getItemInMainHand()) != UniqueItem.VAMPIRE_BLADE) return;
        double heal = e.getFinalDamage() * 0.25;
        if (heal <= 0) return;
        p.setHealth(Math.min(maxHealth(p), p.getHealth() + heal));
        p.getWorld().spawnParticle(Particle.HEART, p.getLocation().add(0, 1.8, 0), 2, 0.2, 0.2, 0.2);
    }

    // ---------- Лук «Шквал» ----------

    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (read(e.getBow()) != UniqueItem.STORM_BOW) return;
        if (!(e.getProjectile() instanceof AbstractArrow main)) return;
        Vector vel = main.getVelocity();
        double speed = vel.length();
        Vector dir = vel.clone().normalize();
        for (int i = -1; i <= 1; i += 2) {
            Vector d = dir.clone().rotateAroundY(Math.toRadians(8 * i));
            Arrow extra = p.getWorld().spawnArrow(main.getLocation(), d, (float) speed, 0f);
            extra.setShooter(p);
            extra.setCritical(main.isCritical());
            extra.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        }
    }

    // ---------- Посох, Перо, Рог, Сердце (ПКМ) ----------

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        ItemStack hand = p.getInventory().getItemInMainHand();
        UniqueItem u = read(hand);
        if (u == null) return;

        switch (u) {
            case HEAL_STAFF -> {
                e.setCancelled(true);
                if (cooling(p, u, 20_000)) return;
                healArea(p);
            }
            case WIND_FEATHER -> {
                e.setCancelled(true);
                if (cooling(p, u, 4_000)) return;
                Vector v = p.getLocation().getDirection().multiply(1.6);
                v.setY(Math.max(0.45, v.getY() * 0.5 + 0.3));
                p.setVelocity(v);
                p.setFallDistance(0);
                p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation(), 12, 0.3, 0.1, 0.3, 0.02);
            }
            case GUARD_HORN -> {
                if (cooling(p, u, 120_000)) {
                    e.setCancelled(true);
                    return;
                }
                summonGolems(p);
            }
            case BOSS_HEART -> {
                e.setCancelled(true);
                hand.setAmount(hand.getAmount() - 1);
                p.setHealth(maxHealth(p));
                p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 2400, 3, false, true, true));
                p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 400, 1, false, true, true));
                p.getWorld().spawnParticle(Particle.HEART, p.getLocation().add(0, 1.8, 0), 12, 0.5, 0.5, 0.5);
                plugin.msg(p, "&6Сердце Хранителя наполняет вас силой!");
            }
            default -> {
            }
        }
    }

    private void healArea(Player p) {
        List<Player> targets = new ArrayList<>();
        targets.add(p);
        for (Entity en : p.getNearbyEntities(6, 6, 6)) {
            if (en instanceof Player other) targets.add(other);
        }
        for (Player t : targets) {
            t.setHealth(Math.min(maxHealth(t), t.getHealth() + 8));
            t.getWorld().spawnParticle(Particle.HEART, t.getLocation().add(0, 1.8, 0), 5, 0.3, 0.3, 0.3);
        }
        p.getWorld().playSound(p.getLocation(), "minecraft:entity.player.levelup", 1f, 1.2f);
    }

    private void summonGolems(Player p) {
        Location base = p.getLocation();
        for (int i = 0; i < 2; i++) {
            Location sp = base.clone().add(i == 0 ? 2 : -2, 0, 0);
            IronGolem g = base.getWorld().spawn(sp, IronGolem.class, golem -> {
                golem.setPlayerCreated(true);
                golem.customName(Component.text("Страж " + p.getName(), NamedTextColor.GOLD));
                golem.setCustomNameVisible(true);
            });
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (g.isValid()) g.remove();
            }, 1200L);
        }
    }

    // ---------- Кирка Плавильщика ----------

    @EventHandler(ignoreCancelled = true)
    public void onDrops(BlockDropItemEvent e) {
        if (read(e.getPlayer().getInventory().getItemInMainHand()) != UniqueItem.SMELT_PICK) return;
        for (Item it : e.getItems()) {
            ItemStack st = it.getItemStack();
            Material to = SMELT.get(st.getType());
            if (to != null) it.setItemStack(new ItemStack(to, st.getAmount()));
        }
    }

    // ---------- Сапоги Облака и Нагрудник Берсерка ----------

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;

        if (e.getCause() == EntityDamageEvent.DamageCause.FALL
                && read(p.getInventory().getBoots()) == UniqueItem.CLOUD_BOOTS) {
            e.setCancelled(true);
            return;
        }

        if (read(p.getInventory().getChestplate()) == UniqueItem.BERSERK_PLATE) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline() || p.isDead() || p.getHealth() > 6) return;
                if (read(p.getInventory().getChestplate()) != UniqueItem.BERSERK_PLATE) return;
                if (!ready(p, UniqueItem.BERSERK_PLATE, 60_000)) return;
                p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 200, 1, false, true, true));
                p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 200, 1, false, true, true));
                plugin.msg(p, "&cНагрудник Берсерка пробуждает ярость!");
            });
        }
    }

    // ---------- постоянные эффекты (вызывается раз в 2 секунды) ----------

    public void tickEffects() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (read(p.getInventory().getBoots()) == UniqueItem.CLOUD_BOOTS) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 100, 0, true, false, false));
            }
            if (read(p.getInventory().getHelmet()) == UniqueItem.MINER_HELM) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, 320, 0, true, false, false));
                p.addPotionEffect(new PotionEffect(PotionEffectType.WATER_BREATHING, 100, 0, true, false, false));
            }
        }
    }
}
