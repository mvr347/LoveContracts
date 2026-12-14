package me.lovelace.lovecontracts.npc.dialog;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** What each NPC says in its dialog window and which buttons it has, read from npc_dialogs.yml. */
public final class NpcDialogs {

    /** What the NPC's main button does. */
    public enum Main { BOARD, FUNCTION, NONE }

    public record Entry(String id, String key, Main main, String mainLabel, String game, String gameLabel, long gameBet,
                        List<String> greetings, List<String> smallTalk, String sound, float pitch,
                        List<String> hello, List<String> bye) {
    }

    /**
     * A rumor the NPC tells on request (2026-12-12). {@code tier}: the least closeness needed to hear it; {@code unlessKnows}: an
     * NPC spec (like a dialog key, e.g. {@code @tag:loveshops_type=wanderer}) - the rumor is not told to a player who already
     * knows that NPC or has finished a personal chain, because for them it is no news. {@code requiresWanderer}: told only while
     * the wanderer of LoveShops really is in town (a rumor about an arrival that did not happen would be a lie).
     */
    /**
     * A custom button of an NPC window ({@code actions:} in npc_dialogs.yml, 2026-12-14): an optional price, an optional tier gate,
     * an optional one-time grant key (shared by every action with the same key) and a console command ({@code %player%}).
     * {@code say} is the NPC's answer after it ran. {@code ack}: the command must confirm itself by setting the player metadata
     * {@link NpcDialogWindow#ACK_KEY} (a dispatched console command reports "found" even when it refused, so the answer is read
     * from the metadata the command sets only on real success); without the confirmation the price is given back.
     */
    public record Action(String id, String label, String price, String command, me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier tier,
                         String once, String say, String onceSay, boolean ack) { }

    public record TownRumor(me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier tier, List<String> lines, String unlessKnows, boolean requiresWanderer) {
    }

    public record Labels(String questPrefix, String smallTalk, String smallTalkDone, String close, String gameDefault, String noGamePlugin,
                         String story, String storyDone) {
    }

    /** A story an NPC tells once the player is at least this close to it. */
    public record Story(me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier tier, List<String> lines) {
    }

    /**
     * What an NPC says beyond "how are you" (2026-11-30): other wordings for the talk button, extra talk lines for
     * friends, rumours anyone close enough may hear, and stories that open with the relationship tier.
     */
    public record Flavor(List<String> talkLabels, List<String> friendTalk, List<String> rumors, List<Story> stories) {
        public static final Flavor EMPTY = new Flavor(List.of(), List.of(), List.of(), List.of());
    }

    private final Map<String, Flavor> flavors = new HashMap<>();
    /** Entry id to the label of its "ask for rumors" button (only NPCs that spread rumors have one). */
    private final Map<String, String> rumorLabels = new HashMap<>();
    private final Map<String, List<Action>> actions = new HashMap<>();
    private final Map<String, List<TownRumor>> townRumors = new HashMap<>();
    /** Entry id to the closest-tier gate of its game; absent = anyone may play. */
    private final Map<String, me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier> gameTiers = new HashMap<>();
    private Flavor commonFlavor = Flavor.EMPTY;

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    /** Chat lines every NPC may say when a menu is opened ("hello") and closed ("bye"); an NPC's own lists win. */
    private List<String> commonHello = List.of(), commonBye = List.of();
    private final Labels labels;
    /** Last line index shown to a player for an NPC and a pool, so that the same line never repeats at once. */
    private final Map<String, Integer> lastLine = new java.util.concurrent.ConcurrentHashMap<>();

    private NpcDialogs(Labels labels) {
        this.labels = labels;
    }

    /** The key LoveContracts used for the innkeeper before 2026-11-29: it never matched a real tag, so it is replaced. */
    private static final String BROKEN_INNKEEPER_KEY = "@brew:saloonkeeper_main";

    /**
     * The server's npc_dialogs.yml wins, but NPCs that exist only in the bundled file (added by an update) are taken
     * from it, so a server that kept its old file still gets the new windows. An old broken key is replaced too.
     */
    public static NpcDialogs loadMerged(ConfigurationSection server, ConfigurationSection defaults) {
        NpcDialogs dialogs = load(server);
        NpcDialogs bundled = load(defaults);
        if (dialogs.commonHello.isEmpty()) dialogs.commonHello = bundled.commonHello;
        else if (!has(server, "common.more-hello")) dialogs.commonHello = joined(dialogs.commonHello, extras(defaults, "common.more-hello"));
        if (dialogs.commonBye.isEmpty()) dialogs.commonBye = bundled.commonBye;
        else if (!has(server, "common.more-bye")) dialogs.commonBye = joined(dialogs.commonBye, extras(defaults, "common.more-bye"));
        for (Entry entry : bundled.entries.values()) {
            Entry have = dialogs.entries.get(entry.id());
            if (have == null) dialogs.entries.put(entry.id(), entry);
            else if (BROKEN_INNKEEPER_KEY.equals(have.key()) && !BROKEN_INNKEEPER_KEY.equals(entry.key())) {
                dialogs.entries.put(entry.id(), new Entry(have.id(), entry.key(), have.main(), have.mainLabel(), have.game(),
                        have.gameLabel(), have.gameBet(), have.greetings(), have.smallTalk(), have.sound().isEmpty() ? entry.sound() : have.sound(),
                        have.sound().isEmpty() ? entry.pitch() : have.pitch(), have.hello(), have.bye()));
            } else if (have.sound().isEmpty() && !entry.sound().isEmpty()) {
                dialogs.entries.put(entry.id(), new Entry(have.id(), have.key(), have.main(), have.mainLabel(), have.game(),
                        have.gameLabel(), have.gameBet(), have.greetings(), have.smallTalk(), entry.sound(), entry.pitch(), have.hello(), have.bye()));
            }
            if (have != null) addExtraLines(dialogs, server, defaults, entry.id());
            // An old file has no rumors button: the bundled one applies until the owner writes their own rumor-label.
            if (have != null && !has(server, "npcs." + entry.id() + ".rumor-label") && bundled.rumorLabels.containsKey(entry.id())) {
                dialogs.rumorLabels.put(entry.id(), bundled.rumorLabels.get(entry.id()));
                dialogs.townRumors.put(entry.id(), bundled.townRumors.getOrDefault(entry.id(), List.of()));
            }
            // An old file has no actions: the bundled buttons apply until the owner writes their own list.
            if (have != null && !has(server, "npcs." + entry.id() + ".actions") && bundled.actions.containsKey(entry.id())) {
                dialogs.actions.put(entry.id(), bundled.actions.get(entry.id()));
            }
            // An old file has no game-tier: the bundled gate applies until the owner writes their own (even an empty one).
            if (have != null && !has(server, "npcs." + entry.id() + ".game-tier") && bundled.gameTiers.containsKey(entry.id())) {
                dialogs.gameTiers.put(entry.id(), bundled.gameTiers.get(entry.id()));
            }
            if (have != null) dialogs.flavors.put(entry.id(), mergedFlavor(server, "npcs." + entry.id() + ".",
                    dialogs.flavors.getOrDefault(entry.id(), Flavor.EMPTY), bundled.flavors.getOrDefault(entry.id(), Flavor.EMPTY)));
        }
        // An old npc_dialogs.yml has none of the new pools: each missing key comes from the bundled file, one by one.
        dialogs.commonFlavor = mergedFlavor(server, "common.", dialogs.commonFlavor, bundled.commonFlavor);
        return dialogs;
    }

    private static Flavor mergedFlavor(ConfigurationSection server, String base, Flavor own, Flavor bundled) {
        return new Flavor(has(server, base + "talk-labels") ? own.talkLabels() : bundled.talkLabels(),
                has(server, base + "friend-talk") ? own.friendTalk() : bundled.friendTalk(),
                has(server, base + "rumors") ? own.rumors() : bundled.rumors(),
                has(server, base + "stories") ? own.stories() : bundled.stories());
    }

    /**
     * 2026-11-30: new lines shipped by an update live under more-greetings / more-small-talk (and common.more-hello /
     * more-bye) of the bundled file. They are appended to a server's own lists, otherwise a server that kept its old
     * file would never get them. A server opts out of an NPC's extras by writing the same key itself (even empty).
     */
    private static void addExtraLines(NpcDialogs dialogs, ConfigurationSection server, ConfigurationSection defaults, String id) {
        Entry have = dialogs.entries.get(id);
        if (have == null) return;
        String base = "npcs." + id + ".";
        List<String> greetings = has(server, base + "more-greetings") ? have.greetings()
                : joined(have.greetings(), extras(defaults, base + "more-greetings"));
        List<String> talk = has(server, base + "more-small-talk") ? have.smallTalk()
                : joined(have.smallTalk(), extras(defaults, base + "more-small-talk"));
        if (greetings.equals(have.greetings()) && talk.equals(have.smallTalk())) return;
        dialogs.entries.put(id, new Entry(have.id(), have.key(), have.main(), have.mainLabel(), have.game(), have.gameLabel(), have.gameBet(),
                greetings, talk, have.sound(), have.pitch(), have.hello(), have.bye()));
    }

    private static boolean has(ConfigurationSection root, String path) {
        return root != null && root.contains(path);
    }

    private static List<String> extras(ConfigurationSection root, String path) {
        return root == null ? List.of() : root.getStringList(path);
    }

    /** The lists joined without duplicates, order kept. */
    private static List<String> joined(List<String> first, List<String> second) {
        var out = new java.util.LinkedHashSet<String>(first);
        out.addAll(second);
        return List.copyOf(out);
    }

    public static NpcDialogs load(ConfigurationSection root) {
        ConfigurationSection b = root == null ? null : root.getConfigurationSection("buttons");
        Labels labels = new Labels(
                text(b, "quest-prefix", "[ЗАДАНИЕ] "), text(b, "small-talk", "Как дела?"), text(b, "small-talk-done", "Вы уже поговорили"), text(b, "close", "Закрыть"),
                text(b, "game-default", "Сыграем во что-то"), text(b, "no-game-plugin", "Игры сейчас недоступны."),
                text(b, "story", "Расскажи историю"), text(b, "story-done", "Пока больше нечего рассказать"));
        NpcDialogs dialogs = new NpcDialogs(labels);
        ConfigurationSection common = root == null ? null : root.getConfigurationSection("common");
        if (common != null) {
            dialogs.commonFlavor = flavorOf(common);
            dialogs.commonHello = joined(common.getStringList("hello"), common.getStringList("more-hello"));
            dialogs.commonBye = joined(common.getStringList("bye"), common.getStringList("more-bye"));
        }
        ConfigurationSection npcs = root == null ? null : root.getConfigurationSection("npcs");
        if (npcs == null) return dialogs;
        for (String id : npcs.getKeys(false)) {
            ConfigurationSection s = npcs.getConfigurationSection(id);
            if (s == null || s.getString("key", "").isBlank()) continue;
            Main main;
            try {
                main = Main.valueOf(s.getString("main", "function").trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                main = Main.FUNCTION;
            }
            String game = s.getString("game", "");
            dialogs.entries.put(id, new Entry(id, upgradeKey(s.getString("key").trim()), main,
                    s.getString("main-label", ""), game == null ? "" : game.trim().toUpperCase(Locale.ROOT),
                    s.getString("game-label", ""), Math.max(0L, s.getLong("game-bet", 0L)), joined(s.getStringList("greetings"), s.getStringList("more-greetings")),
                    joined(s.getStringList("small-talk"), s.getStringList("more-small-talk")), s.getString("sound", "").trim(),
                    (float) s.getDouble("sound-pitch", 1.0), List.copyOf(s.getStringList("hello")), List.copyOf(s.getStringList("bye"))));
            dialogs.flavors.put(id, flavorOf(s));
            String rumorLabel = s.getString("rumor-label", "");
            if (rumorLabel != null && !rumorLabel.isBlank()) {
                dialogs.rumorLabels.put(id, rumorLabel.trim());
                var rumors = new ArrayList<TownRumor>();
                for (Map<?, ?> raw : s.getMapList("town-rumors")) {
                    Object text = raw.get("text");
                    var lines = new ArrayList<String>();
                    if (text instanceof List<?> list) for (Object o : list) lines.add(String.valueOf(o));
                    else if (text != null) lines.add(String.valueOf(text));
                    if (lines.isEmpty()) continue;
                    var tier = me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.STRANGER;
                    Object rawTier = raw.get("tier");
                    if (rawTier != null) {
                        try {
                            tier = me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.valueOf(String.valueOf(rawTier).trim().toUpperCase(Locale.ROOT));
                        } catch (IllegalArgumentException ignored) {
                            // a misspelt tier means "anyone"
                        }
                    }
                    Object unless = raw.get("unless-knows");
                    rumors.add(new TownRumor(tier, List.copyOf(lines), unless == null ? "" : String.valueOf(unless).trim(),
                            "wanderer-active".equalsIgnoreCase(String.valueOf(raw.get("requires")).trim())));
                }
                dialogs.townRumors.put(id, List.copyOf(rumors));
            }
            var parsed = parseActions(s);
            if (!parsed.isEmpty()) dialogs.actions.put(id, parsed);
            // game-tier: the NPC plays only with a player who is at least this close (2026-12-12); a typo means no gate.
            String gateRaw = s.getString("game-tier", "");
            if (gateRaw != null && !gateRaw.isBlank()) {
                try {
                    dialogs.gameTiers.put(id, me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.valueOf(gateRaw.trim().toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException ignored) {
                    // unknown tier name: the game stays open rather than silently locked forever
                }
            }
        }
        return dialogs;
    }

    /** Reads talk-labels, friend-talk, rumors and stories of an entry or of {@code common}. */
    private static Flavor flavorOf(ConfigurationSection s) {
        var stories = new ArrayList<Story>();
        for (Map<?, ?> raw : s.getMapList("stories")) {
            Object text = raw.get("text");
            var lines = new ArrayList<String>();
            if (text instanceof List<?> list) for (Object o : list) lines.add(String.valueOf(o));
            else if (text != null) lines.add(String.valueOf(text));
            if (lines.isEmpty()) continue;
            var tier = me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.ACQUAINTANCE;
            try {
                tier = me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.valueOf(String.valueOf(raw.get("tier")).trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException keepDefault) {
                // a missing or misspelt tier means "acquaintance"
            }
            stories.add(new Story(tier, List.copyOf(lines)));
        }
        return new Flavor(List.copyOf(s.getStringList("talk-labels")), List.copyOf(s.getStringList("friend-talk")),
                List.copyOf(s.getStringList("rumors")), List.copyOf(stories));
    }

    /** The talk-button wordings, friend talk, rumours and stories of an NPC; the common pools fill what it has none of. */
    /** The label of the rumors button, or blank when this NPC does not spread rumors. */
    /** The astrologer became the meteorologist (2026-12-14): an old file keeps matching both tags, so the NPC is found before and after the retag. */
    static String upgradeKey(String key) {
        return "@tag:calamity-role=astrologer".equals(key) ? "@tag:calamity-role=meteorologist|@tag:calamity-role=astrologer" : key;
    }

    private static List<Action> parseActions(ConfigurationSection s) {
        var out = new ArrayList<Action>();
        for (Map<?, ?> raw : s.getMapList("actions")) {
            String id = String.valueOf(raw.get("id") == null ? "" : raw.get("id")).trim();
            String label = String.valueOf(raw.get("label") == null ? "" : raw.get("label")).trim();
            String command = String.valueOf(raw.get("command") == null ? "" : raw.get("command")).trim();
            // "done" is the payload of a greyed button: an action with that id would never be clickable.
            if (id.isEmpty() || label.isEmpty() || command.isEmpty() || NpcDialogWindow.DONE.equals(id)) continue;
            var tier = me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.STRANGER;
            Object rawTier = raw.get("tier");
            if (rawTier != null) {
                try {
                    tier = me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.valueOf(String.valueOf(rawTier).trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ignored) {
                    // a misspelt tier means "anyone"
                }
            }
            out.add(new Action(id, label, text(raw.get("price")), command, tier, text(raw.get("once")), text(raw.get("say")), text(raw.get("once-say")),
                    Boolean.parseBoolean(text(raw.get("ack")))));
        }
        return List.copyOf(out);
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    public List<Action> actions(Entry entry) {
        return actions.getOrDefault(entry.id(), List.of());
    }

    public String rumorLabel(Entry entry) {
        return rumorLabels.getOrDefault(entry.id(), "");
    }

    public List<TownRumor> townRumors(Entry entry) {
        return townRumors.getOrDefault(entry.id(), List.of());
    }

    /** The tier a player must have with this NPC before it plays, or STRANGER when there is no gate. */
    public me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier gameTier(Entry entry) {
        return gameTiers.getOrDefault(entry.id(), me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.STRANGER);
    }

    public Flavor flavorOf(Entry entry) {
        Flavor own = flavors.getOrDefault(entry.id(), Flavor.EMPTY);
        var friendTalk = new ArrayList<>(own.friendTalk());
        friendTalk.addAll(commonFlavor.friendTalk());
        var rumors = new ArrayList<>(own.rumors());
        rumors.addAll(commonFlavor.rumors());
        return new Flavor(own.talkLabels().isEmpty() ? commonFlavor.talkLabels() : own.talkLabels(),
                List.copyOf(friendTalk), List.copyOf(rumors), own.stories());
    }

    private static String text(ConfigurationSection s, String key, String fallback) {
        return s == null ? fallback : s.getString(key, fallback);
    }

    /**
     * The words of the talk button for a closeness tier: the list is read in tier order (stranger, acquaintance, friend, close
     * friend), a shorter list repeats its last entry. Fixed per tier on purpose (owner, 2026-12-14): picking at random made the
     * button change its text on every opening of the window, which read as the NPC "not remembering" the player.
     */
    public static String talkLabelFor(List<String> labels, me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier tier) {
        if (labels == null || labels.isEmpty()) return "";
        return labels.get(Math.min(tier.ordinal(), labels.size() - 1));
    }

    /** The hello lines of an NPC (its own, or the common ones). */
    public List<String> helloOf(Entry entry) {
        return entry.hello().isEmpty() ? commonHello : entry.hello();
    }

    public List<String> byeOf(Entry entry) {
        return entry.bye().isEmpty() ? commonBye : entry.bye();
    }

    public Labels labels() {
        return labels;
    }

    public Collection<Entry> entries() {
        return entries.values();
    }

    /**
     * A random line of the pool, never the one this player got last time from the same pool (when the pool has more
     * than one line). {@code pool} tells the greeting and small-talk pools of one NPC apart.
     */
    public String pick(java.util.UUID player, Entry entry, String pool, List<String> lines) {
        if (lines.isEmpty()) return "";
        if (lines.size() == 1) return lines.get(0);
        String memory = player + ":" + entry.id() + ":" + pool;
        int last = lastLine.getOrDefault(memory, -1);
        int next;
        do {
            next = ThreadLocalRandom.current().nextInt(lines.size());
        } while (next == last);
        lastLine.put(memory, next);
        return lines.get(next);
    }

    /** Forgets what a player was told (they left). */
    public void forget(java.util.UUID player) {
        lastLine.keySet().removeIf(k -> k.startsWith(player + ":"));
    }

    public List<String> ids() {
        return new ArrayList<>(entries.keySet());
    }
}
