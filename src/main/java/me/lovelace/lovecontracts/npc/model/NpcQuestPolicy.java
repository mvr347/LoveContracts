package me.lovelace.lovecontracts.npc.model;

/** Eligibility shared by NPC offers and acceptance; cooldown survives reconnects. */
public final class NpcQuestPolicy {
    private NpcQuestPolicy() {}
    /** A chain with {@code requires-completed} is offered only after that chain; an unloaded history proves nothing. */
    public static boolean prerequisiteMet(String required, java.util.Map<String, Long> history) {
        return required == null || history != null && history.containsKey(required);
    }
    public static boolean available(boolean loaded, boolean active, boolean repeatable, Long lastCompleted, int cooldownMinutes, long now) {
        if (!loaded || active) return false;
        return lastCompleted == null || repeatable && now - lastCompleted >= Math.max(0, cooldownMinutes) * 60_000L;
    }
}
