package me.lovelace.lovecontracts.npc.relation;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** The {@code npc_affinity} table: points of one player with one NPC (the key is the NPC itself, not its dialog entry). */
public final class AffinityStorage {
    private AffinityStorage() {
    }

    public static void initialize(Connection c) throws SQLException {
        try (var q = c.createStatement()) {
            q.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS npc_affinity (
                      player_uuid VARCHAR(36) NOT NULL, npc_key VARCHAR(128) NOT NULL,
                      points INTEGER NOT NULL DEFAULT 0, day INTEGER NOT NULL DEFAULT -1,
                      gained_today INTEGER NOT NULL DEFAULT 0,
                      PRIMARY KEY (player_uuid, npc_key))
                    """);
        }
    }

    public static Map<String, NpcAffinity.Row> load(Connection c, UUID player) throws SQLException {
        Map<String, NpcAffinity.Row> out = new HashMap<>();
        try (var q = c.prepareStatement("SELECT npc_key,points,day,gained_today FROM npc_affinity WHERE player_uuid=?")) {
            q.setString(1, player.toString());
            try (var rs = q.executeQuery()) {
                while (rs.next()) out.put(rs.getString(1), new NpcAffinity.Row(rs.getInt(2), rs.getLong(3), rs.getInt(4)));
            }
        }
        return out;
    }

    public static void save(Connection c, UUID player, String npcKey, NpcAffinity.Row row) throws SQLException {
        try (var q = c.prepareStatement("""
                INSERT INTO npc_affinity(player_uuid,npc_key,points,day,gained_today) VALUES(?,?,?,?,?)
                ON CONFLICT(player_uuid,npc_key) DO UPDATE SET points=excluded.points,day=excluded.day,
                gained_today=excluded.gained_today
                """)) {
            q.setString(1, player.toString());
            q.setString(2, npcKey);
            q.setInt(3, row.points());
            q.setLong(4, row.day());
            q.setInt(5, row.gainedToday());
            q.executeUpdate();
        }
    }
}
