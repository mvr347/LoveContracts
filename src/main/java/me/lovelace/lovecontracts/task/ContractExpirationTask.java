package me.lovelace.lovecontracts.task;

import me.lovelace.lovecontracts.util.Notify;
import me.lovelace.lovecontracts.LoveContracts;
import me.lovelace.lovecontracts.model.Contract;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

public class ContractExpirationTask implements Runnable {

    private final LoveContracts plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();

    public ContractExpirationTask(LoveContracts plugin) {
        this.plugin = plugin;
    }

    /** What the sweep should do with one active contract. */
    enum Verdict { EXPIRED, WARN, NOTHING }

    static Verdict verdict(long elapsedMinutes, long totalMinutes, int warnMinutes) {
        long left = totalMinutes - elapsedMinutes;
        if (elapsedMinutes >= totalMinutes) return Verdict.EXPIRED;
        if (left <= warnMinutes && left > 0) return Verdict.WARN;
        return Verdict.NOTHING;
    }

    @Override
    public void run() {
        int warnMinutes = plugin.getConfig().getInt("rotation.warning-before-expiration-minutes", 5);
        // This task runs on an async timer: it only reads the database and decides. Everything that touches
        // players (lookup, messages) is collected here and handed to the main thread below. The sweep runs once a
        // minute and the text names the minutes left, so each message is a countdown step rather than a repeat.
        List<Map.Entry<UUID, Long>> warnings = new ArrayList<>();

        try (Connection conn = plugin.getDatabase().getConnection()) {
            List<String[]> activeContracts = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement("""
                SELECT player_uuid, contract_id, accepted_at FROM player_contracts
                WHERE completed_at IS NULL AND failed_at IS NULL
                """);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    activeContracts.add(new String[]{rs.getString(1), rs.getString(2), rs.getString(3)});
                }
            }

            for (String[] row : activeContracts) {
                UUID uuid = UUID.fromString(row[0]);
                Contract c = plugin.getRegistry().getContract(row[1]);
                if (c == null) continue;

                java.time.Instant acceptedAt;
                try {
                    acceptedAt = java.time.Instant.parse(row[2].replace(" ", "T") + "Z");
                } catch (Exception e) {
                    acceptedAt = java.time.Instant.now();
                }

                long elapsedMinutes = java.time.Duration.between(acceptedAt, java.time.Instant.now()).toMinutes();
                long totalMinutes = c.getExpirationMinutes();

                switch (verdict(elapsedMinutes, totalMinutes, warnMinutes)) {
                    // failContract hops threads itself (async DB write, main-thread cleanup)
                    case EXPIRED -> plugin.getContractManager().failContract(uuid, c);
                    case WARN -> warnings.add(Map.entry(uuid, totalMinutes - elapsedMinutes));
                    case NOTHING -> { }
                }
            }

        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "[Expiration] Task error", e);
        }

        if (!warnings.isEmpty() && plugin.isEnabled()) {
            try {
                Bukkit.getScheduler().runTask(plugin, () -> sendWarnings(warnings));
            } catch (RuntimeException disabled) {
                // plugin shut down between the check and the call: nobody is left to warn
            }
        }
    }

    /** Main thread: player lookup and messages. */
    private void sendWarnings(List<Map.Entry<UUID, Long>> warnings) {
        String template = plugin.getConfig().getString("rotation.expiration-warning",
                "<yellow>⚠ Срок действия вашего контракта истекает через {TIME} мин.!</yellow>");
        for (Map.Entry<UUID, Long> warning : warnings) {
            Player p = Bukkit.getPlayer(warning.getKey());
            if (p != null && p.isOnline()) {
                Notify.important(p, mm.deserialize(template.replace("{TIME}", String.valueOf(warning.getValue()))));
            }
        }
    }
}
