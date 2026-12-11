package me.lovelace.lovecontracts.model;

import dev.lovelace.lovecore.api.LoveCore;
import dev.lovelace.lovecore.api.economy.LoveEconomy;

/**
 * Contract completion reward. Money is physical LoveCore currency, granted through {@link LoveEconomy#give}. This used
 * to also support item stacks, XP and reputation, but those were granted directly by this plugin instead of through
 * LoveCore's physical-coin wallet — exactly what the ecosystem's "one currency" rule forbids — so they were removed.
 *
 * <p>2026-12-10, a conscious departure for NPC QUESTS ONLY: a quest may also carry non-money prizes (a recipe, console
 * commands, basic gems, vanilla items, the Field Bestiary). They are never money: {@link #getAmount()} is 0 for them, so
 * the income budget, the penalty for a failed chain and every "sum of rewards" stay exactly what they were. Generated
 * system contracts and player contracts still parse money only.</p>
 */
public class Reward {

    /** What the reward is. Everything except {@link #MONEY} is a prize handed out by {@code PrizeDelivery}. */
    public enum Kind { MONEY, RECIPE, COMMANDS, GEM, ITEM, BESTIARY }

    private Kind kind = Kind.MONEY;
    /** Recipe id, gem id or material name, by kind. */
    private String payload = "";
    private int count = 1;
    private java.util.List<String> commands = java.util.List.of();

    private final double amount;
    private final double ceiling;
    private final java.util.function.DoubleSupplier ratio;

    private Reward(double amount, java.util.function.DoubleSupplier ratio) {
        this(amount, ratio, Double.MAX_VALUE);
    }

    private Reward(double amount, java.util.function.DoubleSupplier ratio, double ceiling) {
        this.amount = amount;
        this.ratio = ratio;
        this.ceiling = ceiling;
    }

    public static Reward money(double amount) {
        return new Reward(amount, () -> 1.0);
    }

    /** Reward that follows LoveCore's price model: the amount is multiplied by {@code ratio} on every read. */
    public static Reward money(double amount, java.util.function.DoubleSupplier ratio) {
        return new Reward(amount, ratio);
    }

    /** Teaches a LoveBrew recipe (LoveBrew's {@code BreweryAPI#learnRecipe}). */
    public static Reward recipe(String recipeId) {
        return prize(Kind.RECIPE, recipeId, 1, java.util.List.of());
    }

    /** Console commands; {@code %player%} is the player's name. */
    public static Reward commands(java.util.List<String> commands) {
        return prize(Kind.COMMANDS, "", 1, commands);
    }

    /** A basic LoveClaims gem (LoveClaims' {@code LoveClaimsAPI#createBasicGem}). */
    public static Reward gem(String gemId, int amount) {
        return prize(Kind.GEM, gemId, amount, java.util.List.of());
    }

    /** A vanilla item stack. */
    public static Reward item(String material, int amount) {
        return prize(Kind.ITEM, material, amount, java.util.List.of());
    }

    /** The Field Bestiary book (LoveAdaptation). */
    public static Reward bestiary() {
        return prize(Kind.BESTIARY, "", 1, java.util.List.of());
    }

    private static Reward prize(Kind kind, String payload, int count, java.util.List<String> commands) {
        Reward reward = new Reward(0, () -> 1.0);
        reward.kind = kind;
        reward.payload = payload == null ? "" : payload;
        reward.count = Math.max(1, count);
        reward.commands = commands == null ? java.util.List.of() : java.util.List.copyOf(commands);
        return reward;
    }

    public Kind getKind() { return kind; }
    public boolean isMoney() { return kind == Kind.MONEY; }
    public String getPayload() { return payload; }
    public int getCount() { return count; }
    public java.util.List<String> getCommands() { return commands; }

    public Reward capped(long ceiling) {
        return new Reward(amount, ratio, ceiling > 0 ? ceiling : Double.MAX_VALUE);
    }

    /** Money amount; always 0 for a prize, so no sum over rewards ever counts one. */
    public double getAmount() { return kind == Kind.MONEY ? Math.min(ceiling, amount * ratio.getAsDouble()) : 0.0; }

    /** Сумма столбиком: по строке на номинал (MiniMessage с глифами), для лора меню. */
    public java.util.List<String> getDisplayLines() {
        // A prize has no coin rows: its label comes from the prize delivery, which knows the names behind the ids.
        if (kind != Kind.MONEY) return java.util.List.of();
        return me.lovelace.lovecontracts.util.CoinFormat.formatLines(Math.round(getAmount()));
    }

    /** MiniMessage с глифами монет; перед показом прогнать через {@code CoinFormat.resolveGlyphs}. */
    public String getDisplay() {
        if (kind != Kind.MONEY) return "";
        return me.lovelace.lovecontracts.util.CoinFormat.format(Math.round(getAmount()));
    }
}
