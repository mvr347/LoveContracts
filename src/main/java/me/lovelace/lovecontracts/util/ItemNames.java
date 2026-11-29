package me.lovelace.lovecontracts.util;

import org.bukkit.Material;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Player-facing names of items. Quest texts written with raw enum names ("Принесите 64x COBBLESTONE") read as a
 * config dump, so such amounts are rewritten as "64 × Булыжник" wherever a description is shown.
 */
public final class ItemNames {

    private static final Pattern AMOUNT = Pattern.compile("(\\d+)\\s*[xх×X]\\s*([A-Za-z][A-Za-z_]{2,})");

    private static final Map<String, String> RU = Map.ofEntries(
            Map.entry("COBBLESTONE", "Булыжник"), Map.entry("STONE", "Камень"), Map.entry("DIRT", "Земля"),
            Map.entry("SAND", "Песок"), Map.entry("GRAVEL", "Гравий"), Map.entry("GLASS", "Стекло"),
            Map.entry("OAK_LOG", "Дубовое бревно"), Map.entry("BIRCH_LOG", "Берёзовое бревно"),
            Map.entry("SPRUCE_LOG", "Еловое бревно"), Map.entry("OAK_PLANKS", "Дубовые доски"),
            Map.entry("STICK", "Палка"), Map.entry("COAL", "Уголь"), Map.entry("CHARCOAL", "Древесный уголь"),
            Map.entry("IRON_INGOT", "Железный слиток"), Map.entry("GOLD_INGOT", "Золотой слиток"),
            Map.entry("COPPER_INGOT", "Медный слиток"), Map.entry("DIAMOND", "Алмаз"), Map.entry("EMERALD", "Изумруд"),
            Map.entry("REDSTONE", "Красная пыль"), Map.entry("LAPIS_LAZULI", "Лазурит"),
            Map.entry("BREAD", "Хлеб"), Map.entry("APPLE", "Яблоко"), Map.entry("CARROT", "Морковь"),
            Map.entry("POTATO", "Картофель"), Map.entry("BAKED_POTATO", "Печёный картофель"),
            Map.entry("WHEAT", "Пшеница"), Map.entry("WHEAT_SEEDS", "Семена пшеницы"),
            Map.entry("COD", "Треска"), Map.entry("SALMON", "Лосось"), Map.entry("COOKED_COD", "Жареная треска"),
            Map.entry("COOKED_BEEF", "Стейк"), Map.entry("BEEF", "Сырая говядина"),
            Map.entry("COOKED_PORKCHOP", "Жареная свинина"), Map.entry("PORKCHOP", "Сырая свинина"),
            Map.entry("COOKED_CHICKEN", "Жареная курица"), Map.entry("MUTTON", "Сырая баранина"),
            Map.entry("LEATHER", "Кожа"), Map.entry("PAPER", "Бумага"), Map.entry("BOOK", "Книга"),
            Map.entry("TORCH", "Факел"), Map.entry("ARROW", "Стрела"), Map.entry("BOW", "Лук"),
            Map.entry("WHITE_WOOL", "Белая шерсть"), Map.entry("STRING", "Нить"), Map.entry("FEATHER", "Перо"),
            Map.entry("BONE", "Кость"), Map.entry("GUNPOWDER", "Порох"), Map.entry("SLIME_BALL", "Слизь"),
            Map.entry("SUGAR", "Сахар"), Map.entry("EGG", "Яйцо"), Map.entry("MILK_BUCKET", "Ведро молока"),
            Map.entry("PUMPKIN", "Тыква"), Map.entry("MELON_SLICE", "Ломтик арбуза"),
            Map.entry("HONEY_BOTTLE", "Бутылочка мёда"), Map.entry("GLOWSTONE_DUST", "Светящаяся пыль"),
            Map.entry("OBSIDIAN", "Обсидиан"), Map.entry("NETHERRACK", "Незерак"),
            Map.entry("QUARTZ", "Кварц"), Map.entry("BLAZE_ROD", "Огненный стержень"),
            Map.entry("ENDER_PEARL", "Жемчуг Края"), Map.entry("CLAY_BALL", "Глина"), Map.entry("BRICK", "Кирпич"));

    private ItemNames() {
    }

    /** Russian name of a material; unknown ones become "Oak log"-style readable words instead of enum text. */
    public static String name(Material material) {
        return material == null ? "" : name(material.name());
    }

    public static String name(String enumName) {
        String key = enumName.toUpperCase(Locale.ROOT);
        String ru = RU.get(key);
        if (ru != null) return ru;
        String words = key.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    /** A material by any spelling: enum name, camel case ("CobbleStone") or words with stray underscores. */
    private static Material lookup(String raw) {
        Material direct = Material.matchMaterial(raw);
        if (direct != null) return direct;
        String squashed = raw.replace("_", "").toUpperCase(Locale.ROOT);
        for (Material material : Material.values()) {
            if (!material.isLegacy() && material.name().replace("_", "").equals(squashed)) return material;
        }
        return null;
    }

    /** "64x COBBLESTONE" and "64х CobbleStone" become "64 × Булыжник"; everything else is left alone. */
    public static String humanize(String text) {
        if (text == null || text.isEmpty()) return text == null ? "" : text;
        Matcher m = AMOUNT.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            Material material = lookup(m.group(2));
            m.appendReplacement(out, Matcher.quoteReplacement(material == null ? m.group()
                    : m.group(1) + " × " + name(material)));
        }
        m.appendTail(out);
        return out.toString();
    }
}
