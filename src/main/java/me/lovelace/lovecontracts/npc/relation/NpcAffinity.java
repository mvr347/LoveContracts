package me.lovelace.lovecontracts.npc.relation;

/**
 * How an NPC feels about a player (2026-11-30): points earned by talking to the NPC and doing its work grow into
 * tiers; the player's politeness and play style (LoveBehavior) decide how fast, and whether the NPC warms up at all.
 * Pure rules, no Bukkit types, so they are unit-tested.
 */
public final class NpcAffinity {
    private NpcAffinity() {
    }

    public enum Tier {
        STRANGER("Незнакомец"), ACQUAINTANCE("Знакомый"), FRIEND("Приятель"), CLOSE("Друг");

        private final String label;

        Tier(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public boolean atLeast(Tier other) {
            return ordinal() >= other.ordinal();
        }
    }

    /** What the NPC thinks of the player's character, from the two LoveBehavior scales. */
    public enum Mood { TERRIBLE, AGGRESSIVE, NEUTRAL, FRIENDLY }

    /** Points a tier starts at. */
    public record Thresholds(int acquaintance, int friend, int close) {
        public static final Thresholds DEFAULT = new Thresholds(10, 30, 60);

        public Thresholds {
            if (acquaintance < 1 || friend <= acquaintance || close <= friend) {
                throw new IllegalArgumentException("thresholds must grow: " + acquaintance + "/" + friend + "/" + close);
            }
        }
    }

    /** Points of one player with one NPC, and how much of the daily allowance is already used. */
    public record Row(int points, long day, int gainedToday) {
        public static final Row EMPTY = new Row(0, -1, 0);
    }

    public static Tier tier(int points, Thresholds t) {
        if (points >= t.close()) return Tier.CLOSE;
        if (points >= t.friend()) return Tier.FRIEND;
        if (points >= t.acquaintance()) return Tier.ACQUAINTANCE;
        return Tier.STRANGER;
    }

    /** The tier the NPC actually shows: a rude or aggressive player is never treated as a friend, whatever the points. */
    public static Tier cap(Tier tier, Mood mood) {
        return switch (mood) {
            case TERRIBLE -> Tier.STRANGER;
            case AGGRESSIVE -> tier.atLeast(Tier.ACQUAINTANCE) ? Tier.ACQUAINTANCE : tier;
            default -> tier;
        };
    }

    /** Points a base gain is worth to this player: none for the rude, half as much more for the kind. */
    public static int gain(int base, Mood mood) {
        if (base <= 0) return 0;
        return switch (mood) {
            case TERRIBLE, AGGRESSIVE -> 0;
            case FRIENDLY -> (int) Math.ceil(base * 1.5);
            case NEUTRAL -> base;
        };
    }

    /** Adds points, never more than {@code dailyCap} per NPC per day (the allowance restarts each day). */
    public static Row apply(Row old, long today, int amount, int dailyCap) {
        int used = old.day() == today ? old.gainedToday() : 0;
        int room = Math.max(0, dailyCap - used);
        int added = Math.max(0, Math.min(amount, room));
        return new Row(old.points() + added, today, used + added);
    }

    /** Points of the next tier, or -1 at the top. */
    public static int nextThreshold(int points, Thresholds t) {
        if (points < t.acquaintance()) return t.acquaintance();
        if (points < t.friend()) return t.friend();
        if (points < t.close()) return t.close();
        return -1;
    }

    /** Mood from the LoveBehavior steps (0..max) of politeness and play style. */
    public static Mood mood(int politeness, int playstyle, int max) {
        if (politeness <= 0) return Mood.TERRIBLE;
        if (playstyle <= 0) return Mood.AGGRESSIVE;
        if (politeness >= 5 || playstyle >= max) return Mood.FRIENDLY;
        return Mood.NEUTRAL;
    }
}
