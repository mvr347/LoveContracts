package me.lovelace.lovecontracts.npc.relation;

import static me.lovelace.lovecontracts.npc.relation.NpcAffinity.Mood.*;
import static me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class NpcAffinityTest {
    private static final NpcAffinity.Thresholds T = NpcAffinity.Thresholds.DEFAULT;

    @Test
    void pointsGrowIntoTiers() {
        assertEquals(STRANGER, NpcAffinity.tier(0, T));
        assertEquals(STRANGER, NpcAffinity.tier(9, T));
        assertEquals(ACQUAINTANCE, NpcAffinity.tier(10, T));
        assertEquals(FRIEND, NpcAffinity.tier(30, T));
        assertEquals(CLOSE, NpcAffinity.tier(60, T));
        assertEquals(CLOSE, NpcAffinity.tier(500, T));
    }

    @Test
    void aRudePlayerIsNeverAFriendAndGainsNothing() {
        assertEquals(STRANGER, NpcAffinity.cap(CLOSE, TERRIBLE));
        assertEquals(ACQUAINTANCE, NpcAffinity.cap(CLOSE, AGGRESSIVE));
        assertEquals(STRANGER, NpcAffinity.cap(STRANGER, AGGRESSIVE));
        assertEquals(CLOSE, NpcAffinity.cap(CLOSE, FRIENDLY));
        assertEquals(0, NpcAffinity.gain(5, TERRIBLE));
        assertEquals(0, NpcAffinity.gain(5, AGGRESSIVE));
        assertEquals(5, NpcAffinity.gain(5, NEUTRAL));
        assertEquals(8, NpcAffinity.gain(5, FRIENDLY));
        assertEquals(0, NpcAffinity.gain(0, FRIENDLY));
    }

    @Test
    void theDailyCapStopsFarmingAndRestartsTheNextDay() {
        var row = NpcAffinity.Row.EMPTY;
        row = NpcAffinity.apply(row, 100, 6, 8);
        assertEquals(6, row.points());
        row = NpcAffinity.apply(row, 100, 6, 8); // only 2 of the 6 fit today
        assertEquals(8, row.points());
        row = NpcAffinity.apply(row, 100, 1, 8);
        assertEquals(8, row.points());
        row = NpcAffinity.apply(row, 101, 5, 8); // a new day
        assertEquals(13, row.points());
        assertEquals(5, row.gainedToday());
    }

    @Test
    void nextThresholdAndMood() {
        assertEquals(10, NpcAffinity.nextThreshold(0, T));
        assertEquals(30, NpcAffinity.nextThreshold(10, T));
        assertEquals(60, NpcAffinity.nextThreshold(59, T));
        assertEquals(-1, NpcAffinity.nextThreshold(60, T));
        assertEquals(TERRIBLE, NpcAffinity.mood(0, 3, 6));
        assertEquals(AGGRESSIVE, NpcAffinity.mood(3, 0, 6));
        assertEquals(FRIENDLY, NpcAffinity.mood(5, 3, 6));
        assertEquals(FRIENDLY, NpcAffinity.mood(2, 6, 6));
        assertEquals(NEUTRAL, NpcAffinity.mood(3, 3, 6));
    }

    @Test
    void thresholdsMustGrow() {
        assertThrows(IllegalArgumentException.class, () -> new NpcAffinity.Thresholds(10, 10, 60));
        assertThrows(IllegalArgumentException.class, () -> new NpcAffinity.Thresholds(0, 5, 9));
    }
}
