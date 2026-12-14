package me.lovelace.lovecontracts.npc.storage;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

/**
 * One-time grants of NPC dialog buttons (for example the ritual seal of the meteorologist). A row is written BEFORE the
 * item is handed out, so a crash between the two loses the grant rather than doubling it; {@link #release} takes the row
 * back when the hand-out visibly failed. Runs on a writer thread only.
 */
public final class DialogGrantStorage {
    private DialogGrantStorage() {
    }

    public static void initialize(Connection c) throws SQLException {
        try (var q = c.createStatement()) {
            q.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS npc_dialog_grants (
                      player_uuid VARCHAR(36) NOT NULL, grant_key VARCHAR(64) NOT NULL, granted_at INTEGER NOT NULL,
                      PRIMARY KEY (player_uuid, grant_key))
                    """);
        }
    }

    /** True when the row was new, that is the player had not received this grant before. */
    public static boolean claim(Connection c, UUID player, String key, long now) throws SQLException {
        try (var q = c.prepareStatement("INSERT OR IGNORE INTO npc_dialog_grants(player_uuid,grant_key,granted_at) VALUES(?,?,?)")) {
            q.setString(1, player.toString());
            q.setString(2, key);
            q.setLong(3, now);
            return q.executeUpdate() == 1;
        }
    }

    public static void release(Connection c, UUID player, String key) throws SQLException {
        try (var q = c.prepareStatement("DELETE FROM npc_dialog_grants WHERE player_uuid=? AND grant_key=?")) {
            q.setString(1, player.toString());
            q.setString(2, key);
            q.executeUpdate();
        }
    }
}
