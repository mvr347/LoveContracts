package me.lovelace.lovecontracts.npc.dialog;

import java.util.Locale;

/**
 * Pure rules for starting a game with an NPC from the dialog window (kept free of Bukkit so both paths are testable).
 * A free game (bet 0) is confirmed in our own menu and then starts directly with an explicit zero bet; a paid game
 * is handed to LoveActivities without a bet argument so its own bet confirmation opens.
 */
public final class GameLaunch {

    private GameLaunch() {
    }

    /** True when the dialog must show its own confirm before starting (free games only). */
    public static boolean needsDrawnConfirm(long gameBet) {
        return gameBet <= 0;
    }

    /** The command line (without a leading slash) that starts the game. */
    public static String command(String npcKey, String game, long gameBet) {
        String base = "активности npc " + npcKey + " " + game.toLowerCase(Locale.ROOT);
        return gameBet <= 0 ? base + " 0" : base;
    }
}
