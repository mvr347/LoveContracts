package me.lovelace.lovecontracts.integration;

import dev.lovelace.lovecore.api.secrets.SecretBook;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Opens a secret (a hidden achievement) in the LoveCore {@link SecretBook}. The book belongs to LoveEssential; without it
 * nothing happens, and a failure here never breaks the quest or the dialog that called it. Main thread only.
 */
public final class SecretsBridge {
    private SecretsBridge() {
    }

    public static void discover(Player player, String secretId) {
        if (player == null || secretId == null || !Bukkit.isPrimaryThread()) return;
        try {
            var book = Bukkit.getServicesManager().load(SecretBook.class);
            if (book != null) book.discover(player.getUniqueId(), secretId);
        } catch (RuntimeException | LinkageError failure) {
            Bukkit.getLogger().log(Level.WARNING, "[LoveContracts] secret '" + secretId + "' was not recorded", failure);
        }
    }
}
