package me.lovelace.lovecontracts.npc.reward;

import me.lovelace.lovecontracts.model.Reward;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Reads the non-money keys of a quest's {@code rewards:} section (2026-12-10):
 * <pre>
 * rewards:
 *   money: 5i
 *   unlock-recipe: revive_elixir
 *   commands: ["lp user %player% permission set x"]
 *   gems: {domain: 1}
 *   items: {GOLDEN_APPLE: 2}
 *   bestiary: true
 * </pre>
 * Pure (no plugin state): a malformed entry is reported through {@code warn} and skipped, never turned into a wrong prize.
 */
public final class PrizeParser {
    public static final int MAX_STACK = 64;

    private PrizeParser() {
    }

    public static List<Reward> parse(ConfigurationSection sec, Consumer<String> warn) {
        return parse(sec, warn, PrizeParser::bukkitMaterial);
    }

    /** Canonical material name, or null when unknown or air. Needs a bootstrapped server, so tests pass their own resolver. */
    private static String bukkitMaterial(String name) {
        Material material = Material.matchMaterial(name);
        return material == null || material.isAir() ? null : material.name();
    }

    /** @param materials resolves a config name to a canonical material name, or {@code null} when it is not a usable item */
    public static List<Reward> parse(ConfigurationSection sec, Consumer<String> warn, Function<String, String> materials) {
        List<Reward> prizes = new ArrayList<>();
        if (sec == null) return prizes;
        if (sec.contains("unlock-recipe")) {
            String id = sec.getString("unlock-recipe", "").trim();
            if (id.isEmpty()) warn.accept("unlock-recipe is empty");
            else prizes.add(Reward.recipe(id));
        }
        if (sec.contains("commands")) {
            List<String> commands = new ArrayList<>();
            for (String raw : sec.getStringList("commands")) {
                String command = raw == null ? "" : raw.trim();
                if (command.startsWith("/")) command = command.substring(1);
                if (!command.isEmpty()) commands.add(command);
            }
            if (commands.isEmpty()) warn.accept("commands is empty");
            else prizes.add(Reward.commands(commands));
        }
        ConfigurationSection gems = sec.getConfigurationSection("gems");
        if (gems != null) {
            for (String id : gems.getKeys(false)) {
                int amount = clamp(gems.getInt(id, 1));
                if (amount <= 0) warn.accept("gem " + id + ": amount must be positive");
                else prizes.add(Reward.gem(id.toLowerCase(Locale.ROOT), amount));
            }
        }
        ConfigurationSection items = sec.getConfigurationSection("items");
        if (items != null) {
            for (String name : items.getKeys(false)) {
                String material = materials.apply(name);
                int amount = clamp(items.getInt(name, 1));
                if (material == null) warn.accept("item " + name + ": unknown material");
                else if (amount <= 0) warn.accept("item " + name + ": amount must be positive");
                else prizes.add(Reward.item(material, amount));
            }
        }
        if (sec.getBoolean("bestiary", false)) prizes.add(Reward.bestiary());
        return prizes;
    }

    private static int clamp(int amount) {
        return Math.min(amount, MAX_STACK);
    }
}
