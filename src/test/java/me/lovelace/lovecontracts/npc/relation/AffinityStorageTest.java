package me.lovelace.lovecontracts.npc.relation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.sql.DriverManager;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AffinityStorageTest {
    @Test
    void pointsAreKeptPerPlayerAndPerNpcAndUpdatedInPlace() throws Exception {
        try (var c = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            AffinityStorage.initialize(c);
            AffinityStorage.initialize(c); // safe to run on every start
            UUID a = UUID.randomUUID(), b = UUID.randomUUID();
            AffinityStorage.save(c, a, "npc-1", new NpcAffinity.Row(5, 100, 5));
            AffinityStorage.save(c, a, "npc-2", new NpcAffinity.Row(2, 100, 2));
            AffinityStorage.save(c, b, "npc-1", new NpcAffinity.Row(9, 99, 8));
            AffinityStorage.save(c, a, "npc-1", new NpcAffinity.Row(7, 101, 2));
            var rowsA = AffinityStorage.load(c, a);
            assertEquals(2, rowsA.size());
            assertEquals(new NpcAffinity.Row(7, 101, 2), rowsA.get("npc-1"));
            assertEquals(2, rowsA.get("npc-2").points());
            assertEquals(9, AffinityStorage.load(c, b).get("npc-1").points());
            assertNull(AffinityStorage.load(c, UUID.randomUUID()).get("npc-1"));
        }
    }
}
