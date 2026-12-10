package me.lovelace.lovecontracts.npc.reward;

import me.lovelace.lovecontracts.LoveContracts;
import me.lovelace.lovecontracts.model.Reward;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 * Hands out the non-money prizes of a finished NPC quest (2026-12-10). Money keeps going through
 * {@code RewardProcessor}; this class never touches coins. Main thread only.
 *
 * <p>A prize that needs a player in the world (a gem, an item, the Bestiary) is skipped with a warning in the log when
 * the player already logged out; a recipe and console commands only need the player's identity and still run.</p>
 */
public final class PrizeDelivery {
    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final LoveContracts plugin;

    public PrizeDelivery(LoveContracts plugin) {
        this.plugin = plugin;
    }

    /** One display line per prize for the quest card, e.g. {@code Рецепт «Эликсир подъёма»}; money is not listed. */
    public List<String> labels(List<Reward> rewards) {
        List<String> lines = new java.util.ArrayList<>();
        for (Reward reward : rewards) {
            String label = label(reward);
            if (label != null) lines.add(label);
        }
        return lines;
    }

    private String label(Reward reward) {
        return switch (reward.getKind()) {
            case MONEY -> null;
            case RECIPE -> text("prize-recipe", "name", PrizeBridges.recipeName(reward.getPayload()));
            case COMMANDS -> null; // technical, not shown to the player
            case GEM -> text("prize-gem", "name", gemName(reward), "amount", String.valueOf(reward.getCount()));
            case ITEM -> text("prize-item", "name", itemName(reward), "amount", String.valueOf(reward.getCount()));
            case BESTIARY -> text("prize-bestiary");
        };
    }

    private static String gemName(Reward reward) {
        ItemStack gem = PrizeBridges.basicGem(reward.getPayload(), 1);
        return gem == null ? reward.getPayload()
            : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(gem.displayName());
    }

    private static String itemName(Reward reward) {
        Material material = Material.matchMaterial(reward.getPayload());
        return material == null ? reward.getPayload() : me.lovelace.lovecontracts.util.ItemNames.name(material);
    }

    private String text(String key, String... pairs) {
        String raw = plugin.getMessageManager().getRaw("gui." + key, defaultOf(key));
        // Names come from other plugins and yml files: never read them as MiniMessage.
        for (int i = 0; i + 1 < pairs.length; i += 2) raw = raw.replace("{" + pairs[i] + "}", MM.escapeTags(pairs[i + 1]));
        return raw;
    }

    private static String defaultOf(String key) {
        return switch (key) {
            case "prize-recipe" -> "<gray>Рецепт: <white>{name}";
            case "prize-recipe-learned" -> "<green>Вы изучили рецепт: <white>{name}";
            case "prize-received" -> "<green>Получено: <white>{name}";
            case "prize-gem" -> "<gray>Гем: <white>{name} x{amount}";
            case "prize-item" -> "<gray>Предмет: <white>{name} x{amount}";
            default -> "<gray>Полевой Бестиарий";
        };
    }

    /** Delivers every prize of the list to the player; each one reports to the player in the chat. */
    public void deliver(Player player, List<Reward> rewards) {
        for (Reward reward : rewards) {
            if (reward.isMoney()) continue;
            try {
                switch (reward.getKind()) {
                    case RECIPE -> recipe(player, reward);
                    case COMMANDS -> commands(player, reward);
                    case GEM -> stack(player, PrizeBridges.basicGem(reward.getPayload(), reward.getCount()), reward);
                    case ITEM -> stack(player, vanilla(reward), reward);
                    case BESTIARY -> stack(player, PrizeBridges.bestiaryBook(player), reward);
                    default -> { }
                }
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Prize " + reward.getKind() + " " + reward.getPayload()
                    + " failed for " + player.getName() + ": " + e, e);
            }
        }
    }

    private void recipe(Player player, Reward reward) {
        if (!PrizeBridges.learnRecipe(player.getUniqueId(), reward.getPayload())) {
            plugin.getLogger().warning("Quest prize: recipe " + reward.getPayload() + " was not learned by " + player.getName()
                + " (LoveBrew missing or unknown recipe id)");
            return;
        }
        if (player.isOnline()) {
            player.sendMessage(MM.deserialize(text("prize-recipe-learned", "name", PrizeBridges.recipeName(reward.getPayload()))));
        }
    }

    private void commands(Player player, Reward reward) {
        for (String command : reward.getCommands()) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("%player%", player.getName()));
        }
    }

    private static ItemStack vanilla(Reward reward) {
        Material material = Material.matchMaterial(reward.getPayload());
        if (material == null || material.isAir() || !material.isItem()) return null;
        return new ItemStack(material, reward.getCount());
    }

    /** Puts the stack into the inventory; what does not fit is dropped at the player's feet (never lost). */
    private void stack(Player player, ItemStack stack, Reward reward) {
        if (stack == null) {
            plugin.getLogger().warning("Quest prize " + reward.getKind() + " " + reward.getPayload() + " could not be built for "
                + player.getName() + " (plugin missing or unknown id)");
            return;
        }
        if (!player.isOnline()) {
            plugin.getLogger().warning("Quest prize " + reward.getKind() + " " + reward.getPayload() + " lost: "
                + player.getName() + " logged out before it was handed over");
            return;
        }
        for (ItemStack overflow : player.getInventory().addItem(stack).values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), overflow);
        }
        player.sendMessage(MM.deserialize(text("prize-received", "name",
            net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(stack.displayName()))));
    }
}
