package me.lovelace.lovecontracts.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ContractAchievementRewardsTest {
    private Connection db;

    @BeforeEach
    void open() throws Exception {
        db = DriverManager.getConnection("jdbc:sqlite::memory:");
        AchievementEntitlements.initialize(db);
    }

    @AfterEach
    void close() throws Exception {
        db.close();
    }

    @Test
    void onlyOnlinePlayersAreRead() throws Exception {
        UUID online = UUID.randomUUID();
        UUID offline = UUID.randomUUID();
        AchievementEntitlements.enqueue(db, online, "first_contract");
        AchievementEntitlements.enqueue(db, online, "hundred_contracts");
        AchievementEntitlements.enqueue(db, offline, "first_contract");

        Map<UUID, List<String>> pending = ContractAchievementRewards.readPending(db, List.of(online));

        assertEquals(Set.of(online), pending.keySet(), "an offline player's rows must not be read");
        assertEquals(Set.of("first_contract", "hundred_contracts"), new HashSet<>(pending.get(online)));
    }

    @Test
    void noRowsMeansAnEmptyResult() throws Exception {
        assertTrue(ContractAchievementRewards.readPending(db, List.of(UUID.randomUUID())).isEmpty());
        assertTrue(ContractAchievementRewards.readPending(db, List.of()).isEmpty());
    }

    @Test
    void manyOnlinePlayersAreReadInChunks() throws Exception {
        List<UUID> players = new ArrayList<>();
        for (int i = 0; i < 1300; i++) {
            UUID id = UUID.randomUUID();
            players.add(id);
            if (i % 100 == 0) AchievementEntitlements.enqueue(db, id, "reward");
        }

        Map<UUID, List<String>> pending = ContractAchievementRewards.readPending(db, players);

        assertEquals(13, pending.size(), "rows in every chunk must be found, not only those of the first one");
    }

    @Test
    void onlyDeliveredEntitlementsAreDeleted() throws Exception {
        UUID player = UUID.randomUUID();
        AchievementEntitlements.enqueue(db, player, "delivered");
        AchievementEntitlements.enqueue(db, player, "kept");

        ContractAchievementRewards.deleteDelivered(db, Map.of(player, List.of("delivered")));

        Map<UUID, List<String>> left = ContractAchievementRewards.readPending(db, List.of(player));
        assertEquals(List.of("kept"), left.get(player), "an entitlement that did not unlock must stay queued");
        assertFalse(left.get(player).contains("delivered"));
    }

    @Test
    void deletingNothingIsHarmless() throws Exception {
        ContractAchievementRewards.deleteDelivered(db, Map.of());
    }
}
