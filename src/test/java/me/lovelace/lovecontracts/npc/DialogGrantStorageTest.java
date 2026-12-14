package me.lovelace.lovecontracts.npc;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.DriverManager;
import java.util.UUID;
import me.lovelace.lovecontracts.npc.storage.DialogGrantStorage;
import org.junit.jupiter.api.Test;

class DialogGrantStorageTest {
    @Test
    void aGrantIsGivenOnceAndCanBeTakenBackWhenTheHandOutFailed() throws Exception {
        try (var c = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            DialogGrantStorage.initialize(c);
            DialogGrantStorage.initialize(c); // repeatable
            UUID player = UUID.randomUUID(), other = UUID.randomUUID();
            assertTrue(DialogGrantStorage.claim(c, player, "meteorologist-seal", 1));
            assertFalse(DialogGrantStorage.claim(c, player, "meteorologist-seal", 2), "the second claim finds the row: nothing is handed out twice");
            assertTrue(DialogGrantStorage.claim(c, other, "meteorologist-seal", 3), "another player has their own grant");
            assertTrue(DialogGrantStorage.claim(c, player, "another-grant", 4), "another key is independent");
            DialogGrantStorage.release(c, player, "meteorologist-seal");
            assertTrue(DialogGrantStorage.claim(c, player, "meteorologist-seal", 5), "after a failed hand-out the row is released and the player may retry");
        }
    }
}
