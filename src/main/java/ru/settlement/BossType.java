package ru.settlement;

import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.entity.EntityType;

/** 5 боссов. У каждого по 3 уникальные способности. Все — ванильные мобы, увеличенные в размере. */
public enum BossType {
    RUINS("Хранитель Руин", EntityType.WITHER_SKELETON, 2.5, 1.0, 10, 0.27, BossBar.Color.PURPLE,
            new String[]{"Удар по земле", "Призыв слуг", "Иссушающий взгляд"}, new int[]{9, 20, 14}),
    SPIDER("Королева Пауков", EntityType.SPIDER, 3.0, 0.8, 9, 0.33, BossBar.Color.GREEN,
            new String[]{"Свирепый прыжок", "Ядовитое облако", "Паучий рой"}, new int[]{10, 14, 22}),
    BLAZE("Огненный Владыка", EntityType.BLAZE, 2.5, 0.7, 8, 0.28, BossBar.Color.RED,
            new String[]{"Огненный дождь", "Огненное кольцо", "Метеор"}, new int[]{12, 10, 16}),
    GOLEM("Ледяной Голем", EntityType.IRON_GOLEM, 2.0, 1.3, 14, 0.25, BossBar.Color.BLUE,
            new String[]{"Ледяная волна", "Град", "Ледяной покров"}, new int[]{10, 13, 25}),
    ENDER("Эндер-Владыка", EntityType.ENDERMAN, 2.5, 0.9, 10, 0.30, BossBar.Color.PINK,
            new String[]{"Теневой шаг", "Тьма", "Рой эндермитов"}, new int[]{10, 16, 22});

    public final String title;
    public final EntityType entity;
    public final double scale;
    public final double hpMult;
    public final double damage;
    public final double speed;
    public final BossBar.Color barColor;
    public final String[] attacks;
    /** Базовая перезарядка каждой способности, сек */
    public final int[] intervals;

    BossType(String title, EntityType entity, double scale, double hpMult, double damage, double speed,
             BossBar.Color barColor, String[] attacks, int[] intervals) {
        this.title = title;
        this.entity = entity;
        this.scale = scale;
        this.hpMult = hpMult;
        this.damage = damage;
        this.speed = speed;
        this.barColor = barColor;
        this.attacks = attacks;
        this.intervals = intervals;
    }
}
