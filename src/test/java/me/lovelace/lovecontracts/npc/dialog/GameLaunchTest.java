package me.lovelace.lovecontracts.npc.dialog;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class GameLaunchTest {

    @Test
    void freeGameIsConfirmedHereAndStartsWithZeroBet() {
        assertTrue(GameLaunch.needsDrawnConfirm(0));
        assertEquals("активности npc @actor_guildmaster gwent 0", GameLaunch.command("@actor_guildmaster", "GWENT", 0));
    }

    @Test
    void paidGameSkipsDrawnConfirmAndOmitsBetArgument() {
        assertFalse(GameLaunch.needsDrawnConfirm(50));
        assertEquals("активности npc guild gwent", GameLaunch.command("guild", "GWENT", 50));
    }
}
