package me.lovelace.lovecontracts.npc.relation;

import dev.lovelace.lovecore.api.social.BehaviorLevels;
import me.lovelace.lovecontracts.LoveContracts;
import me.lovelace.lovecontracts.player.integration.LoveCoreBridge;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;

/**
 * Per-NPC relationship points of the online players (cache) with write-through storage. The NPC is told apart by its
 * own key, so two sellers keep separate scores even though they share one dialog entry. Gains go through
 * {@link NpcAffinity}: the player's character scales them, a daily cap per NPC stops farming.
 */
public final class NpcRelations implements Listener {
    private static final MiniMessage MM = MiniMessage.miniMessage();
    /** Days without a gain with one NPC after which meeting it again opens the "old friend" secret. */
    private static final int LONG_ABSENCE_DAYS = 30;

    private final LoveContracts plugin;
    private final LoveCoreBridge bridge = new LoveCoreBridge();
    private final Map<UUID, Map<String, NpcAffinity.Row>> cache = new ConcurrentHashMap<>();
    /** One thread: writes of a player reach the database in the order they were made. */
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "LoveContracts-npc-affinity");
        t.setDaemon(true);
        return t;
    });

    public NpcRelations(LoveContracts plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Player online : Bukkit.getOnlinePlayers()) load(online.getUniqueId());
    }

    public void close() {
        writer.shutdown();
        try {
            // The last gains must reach the database before it is closed.
            if (!writer.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)) {
                plugin.getLogger().warning("NPC affinity writes were still pending at shutdown");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Whether the player already gained points with this NPC today (the "first talk of the day" bonus is taken). */
    public boolean gainedToday(UUID player, String npcKey) {
        var rows = cache.get(player);
        var row = rows == null || npcKey == null ? null : rows.get(npcKey);
        return row != null && row.day() == LocalDate.now(ZoneOffset.UTC).toEpochDay() && row.gainedToday() > 0;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        load(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cache.remove(event.getPlayer().getUniqueId());
    }

    private void load(UUID uuid) {
        writer.execute(() -> {
            try (var c = plugin.getDatabase().getConnection()) {
                var rows = AffinityStorage.load(c, uuid);
                // A gain made while the load was running is kept: the loaded rows only fill what is still missing.
                if (!plugin.isEnabled()) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (Bukkit.getPlayer(uuid) == null) return;
                    var live = cache.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());
                    rows.forEach(live::putIfAbsent);
                });
            } catch (SQLException error) {
                plugin.getLogger().log(Level.WARNING, "NPC affinity load failed", error);
            }
        });
    }

    public NpcAffinity.Thresholds thresholds() {
        var cfg = plugin.getConfig();
        try {
            return new NpcAffinity.Thresholds(cfg.getInt("npc.relations.thresholds.acquaintance", 10),
                    cfg.getInt("npc.relations.thresholds.friend", 30), cfg.getInt("npc.relations.thresholds.close", 60));
        } catch (IllegalArgumentException misconfigured) {
            return NpcAffinity.Thresholds.DEFAULT;
        }
    }

    /** Gains of reasons that older config.yml files do not have yet; the shipped config.yml carries the same numbers. */
    static final java.util.Map<String, Integer> DEFAULT_GAINS = java.util.Map.of("meteorologist-game", 4);

    public int points(UUID player, String npcKey) {
        var rows = cache.get(player);
        var row = rows == null || npcKey == null ? null : rows.get(npcKey);
        return row == null ? 0 : row.points();
    }

    public NpcAffinity.Mood mood(UUID player) {
        int politeness = bridge.politenessLevel(player), playstyle = bridge.playstyleLevel(player);
        // Unknown (LoveBehavior missing or the player not loaded yet) counts as neutral, never as rude.
        if (politeness < 0 || playstyle < 0) return NpcAffinity.Mood.NEUTRAL;
        return NpcAffinity.mood(politeness, playstyle, BehaviorLevels.MAX_LEVEL);
    }

    /** The tier the NPC shows this player: the points' tier, held down for a rude character. */
    public NpcAffinity.Tier tier(Player player, String npcKey) {
        return NpcAffinity.cap(NpcAffinity.tier(points(player.getUniqueId(), npcKey), thresholds()), mood(player.getUniqueId()));
    }

    /**
     * Adds the configured gain {@code npc.relations.gains.<reason>} for this NPC and tells the player when the NPC
     * warms up to a new tier. Returns the points really added (0 when capped for the day or for a rude player).
     */
    public int award(Player player, String npcKey, String npcName, String reason) {
        if (player == null || npcKey == null || npcKey.isBlank() || !plugin.getConfig().getBoolean("npc.relations.enabled", true)) return 0;
        UUID uuid = player.getUniqueId();
        // Only load() creates a player's map, so "map present" means "loaded from the database": a gain made before the
        // load finished, or after the player left, is dropped instead of overwriting the stored points with a smaller value.
        var rows = cache.get(uuid);
        if (rows == null || !player.isOnline()) return 0;
        long today = LocalDate.now(ZoneOffset.UTC).toEpochDay();
        var before = rows.getOrDefault(npcKey, NpcAffinity.Row.EMPTY);
        // Secret: coming back to an NPC that already knew the player after a month away (checked before the gain moves the day).
        if ("small-talk".equals(reason) && before.points() > 0 && before.day() >= 0 && today - before.day() >= LONG_ABSENCE_DAYS
                && org.bukkit.Bukkit.isPrimaryThread()) {
            me.lovelace.lovecontracts.integration.SecretsBridge.discover(player, "old_friend");
        }
        // An explicit default hides the jar defaults of a live config that lacks the key, so reasons added by an update are listed in code.
        int base = plugin.getConfig().getInt("npc.relations.gains." + reason, DEFAULT_GAINS.getOrDefault(reason, 0));
        int amount = NpcAffinity.gain(base, mood(uuid));
        if (amount <= 0) return 0;
        var after = NpcAffinity.apply(before, today, amount, Math.max(1, plugin.getConfig().getInt("npc.relations.daily-cap", 8)));
        int added = after.points() - before.points();
        if (added <= 0) return 0;
        rows.put(npcKey, after);
        writer.execute(() -> {
            try (var c = plugin.getDatabase().getConnection()) {
                AffinityStorage.save(c, uuid, npcKey, after);
            } catch (SQLException error) {
                plugin.getLogger().log(Level.WARNING, "NPC affinity save failed", error);
            }
        });
        var t = thresholds();
        var tierBefore = NpcAffinity.tier(before.points(), t);
        var tierAfter = NpcAffinity.tier(after.points(), t);
        if (tierAfter.ordinal() > tierBefore.ordinal() && player.isOnline()) {
            String name = npcName == null || npcName.isBlank() ? "NPC" : MM.escapeTags(npcName);
            player.sendMessage(MM.deserialize("<gold>[" + name + "]</gold> <dark_gray>>></dark_gray> <gray>Кажется, мы стали ближе. Теперь я считаю тебя: <white>"
                    + tierAfter.label().toLowerCase(java.util.Locale.ROOT) + "</white>.</gray>"));
        }
        return added;
    }
}
