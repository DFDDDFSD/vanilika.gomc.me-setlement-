package ru.settlement;

import org.bukkit.Material;

import java.util.EnumSet;

/** Права, которые глава может выдавать участникам поселения */
public enum Perm {
    BUILD("Строить и ломать", Material.IRON_PICKAXE, "Ставить и ломать блоки на территории", true),
    CONTAINERS("Сундуки", Material.CHEST, "Открывать сундуки, бочки, печи и т.д.", true),
    QUESTS("Квесты", Material.WRITABLE_BOOK, "Сдавать предметы и вносить деньги в квесты", true),
    INVITE("Приглашать", Material.NAME_TAG, "Добавлять новых участников", false),
    UPGRADE("Улучшать", Material.NETHER_STAR, "Улучшать поселение и вызывать боссов", false),
    TREE("Дерево и забор", Material.CHERRY_SAPLING, "Менять дерево, включать и выключать забор", false);

    public final String title;
    public final Material icon;
    public final String description;
    public final boolean byDefault;

    Perm(String title, Material icon, String description, boolean byDefault) {
        this.title = title;
        this.icon = icon;
        this.description = description;
        this.byDefault = byDefault;
    }

    /** Права нового участника */
    public static EnumSet<Perm> defaults() {
        EnumSet<Perm> set = EnumSet.noneOf(Perm.class);
        for (Perm p : values()) if (p.byDefault) set.add(p);
        return set;
    }
}
