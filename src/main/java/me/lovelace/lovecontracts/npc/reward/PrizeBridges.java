package me.lovelace.lovecontracts.npc.reward;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.UUID;
import java.util.logging.Level;

/**
 * Reflection links to the plugins that own the prizes. LoveContracts does not depend on any of them: every call answers
 * "not available" (false / null) when the plugin is missing, so a quest still completes and its money is still paid.
 */
public final class PrizeBridges {
    private PrizeBridges() {
    }

    /** Teaches a LoveBrew recipe by id; false when LoveBrew is missing or does not know the recipe. */
    public static boolean learnRecipe(UUID player, String recipeId) {
        Object result = call("LoveBrewing", "dev.lovelace.lovebrew.api.BreweryAPI", true,
            "learnRecipe", new Class<?>[]{UUID.class, String.class}, player, recipeId);
        return Boolean.TRUE.equals(result);
    }

    /** Display name of a LoveBrew recipe, or the id itself when LoveBrew does not answer. */
    public static String recipeName(String recipeId) {
        Object result = call("LoveBrewing", "dev.lovelace.lovebrew.api.BreweryAPI", true,
            "getRecipeName", new Class<?>[]{String.class}, recipeId);
        return result instanceof String name && !name.isBlank() ? name : recipeId;
    }

    /** A basic LoveClaims gem item, or {@code null} (plugin missing, unknown id, not a basic gem). */
    public static ItemStack basicGem(String gemId, int amount) {
        Object result = call("LoveClaims", "me.lovelace.loveclaims.api.LoveClaimsAPI", false,
            "createBasicGem", new Class<?>[]{String.class, int.class}, gemId, amount);
        return result instanceof ItemStack stack ? stack : null;
    }

    /** The Field Bestiary book of LoveAdaptation, or {@code null} when it is not installed. */
    public static ItemStack bestiaryBook(Player player) {
        Object result = call("LoveAdaptation", "me.lovelace.LoveAdaptation.api.LoveAdaptationAPI", true,
            "createBestiaryBook", new Class<?>[]{Player.class}, player);
        return result instanceof ItemStack stack ? stack : null;
    }

    /**
     * Calls {@code method} on the other plugin's API: through the Bukkit services manager ({@code service}) or through the
     * static {@code getInstance()} of the API class. Any failure is logged once per call and answered with {@code null}.
     */
    private static Object call(String pluginName, String className, boolean service, String method, Class<?>[] types, Object... args) {
        try {
            Plugin plugin = Bukkit.getPluginManager().getPlugin(pluginName);
            if (plugin == null || !plugin.isEnabled()) return null;
            Class<?> api = Class.forName(className, true, plugin.getClass().getClassLoader());
            Object target;
            if (service) {
                RegisteredServiceProvider<?> registration = Bukkit.getServicesManager().getRegistration(api);
                if (registration == null) return null;
                target = registration.getProvider();
            } else {
                target = api.getMethod("getInstance").invoke(null);
            }
            return api.getMethod(method, types).invoke(target, args);
        } catch (ReflectiveOperationException | LinkageError e) {
            Bukkit.getLogger().log(Level.WARNING, "[LoveContracts] " + pluginName + "." + method + " failed: " + e, e);
            return null;
        }
    }
}
