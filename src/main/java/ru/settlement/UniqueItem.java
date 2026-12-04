package ru.settlement;

import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;

/** 10 уникальных предметов магазина + предмет, который падает только с босса */
public enum UniqueItem {
    THUNDER_BLADE("Меч Грозы", Material.NETHERITE_SWORD, 250000, true,
            "&7С шансом &e20% &7бьёт молнией по цели", "&7и наносит ещё &c+4 &7урона"),
    VAMPIRE_BLADE("Клинок Вампира", Material.DIAMOND_SWORD, 150000, true,
            "&7Лечит вас на &c25% &7от нанесённого урона"),
    STORM_BOW("Лук «Шквал»", Material.BOW, 120000, true,
            "&7Выпускает сразу &e3 стрелы &7за один выстрел"),
    HEAL_STAFF("Посох Исцеления", Material.BLAZE_ROD, 100000, false,
            "&7ПКМ: лечит вас и союзников рядом на &c4 сердца", "&7Перезарядка: &f20 сек"),
    WIND_FEATHER("Перо Ветра", Material.FEATHER, 60000, false,
            "&7ПКМ: рывок вперёд", "&7Перезарядка: &f4 сек"),
    SMELT_PICK("Кирка Плавильщика", Material.DIAMOND_PICKAXE, 180000, true,
            "&7Добытая руда сразу переплавляется", "&7(железо, золото, медь, булыжник, песок...)"),
    CLOUD_BOOTS("Сапоги Облака", Material.LEATHER_BOOTS, 90000, true,
            "&7Нет урона от падения", "&7И небольшая скорость при ношении"),
    MINER_HELM("Шлем Шахтёра", Material.GOLDEN_HELMET, 80000, true,
            "&7Ночное зрение и дыхание под водой", "&7пока шлем надет"),
    BERSERK_PLATE("Нагрудник Берсерка", Material.NETHERITE_CHESTPLATE, 300000, true,
            "&7Когда здоровья меньше &c3 сердец&7:", "&7сила II и регенерация на 10 сек", "&7Срабатывает раз в 60 сек"),
    GUARD_HORN("Рог Стража", Material.GOAT_HORN, 200000, false,
            "&7ПКМ: призывает &e2 железных голема &7на 60 сек", "&7Перезарядка: &f2 мин"),
    /** Только с босса, в магазине не продаётся */
    BOSS_HEART("Сердце Хранителя", Material.HEART_OF_THE_SEA, 0, false,
            "&7Выпадает только с босса Хранителя Руин", "&7ПКМ: полное здоровье и щит на 2 мин", "&7Одноразовое");

    public final String title;
    public final Material material;
    public final int price;
    public final boolean unbreakable;
    public final String[] lore;

    UniqueItem(String title, Material material, int price, boolean unbreakable, String... lore) {
        this.title = title;
        this.material = material;
        this.price = price;
        this.unbreakable = unbreakable;
        this.lore = lore;
    }

    public static List<UniqueItem> shopItems() {
        List<UniqueItem> list = new ArrayList<>();
        for (UniqueItem u : values()) {
            if (u.price > 0) list.add(u);
        }
        return list;
    }
}
