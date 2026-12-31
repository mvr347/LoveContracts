package me.lovelace.lovecontracts.npc.dialog;

import me.lovelace.lovecontracts.util.NpcTax;
import me.lovelace.lovecontracts.util.CoinFormat;
import dev.lovelace.lovecore.api.npc.NpcHandle;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import me.lovelace.lovecontracts.LoveContracts;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The native dialog a player sees when clicking an NPC from npc_dialogs.yml: a vertical list of text buttons,
 * the first being the active quest of this NPC when there is one. Small talk reopens the window with a new line
 * instead of writing to the chat, so spamming it cannot flood the chat.
 */
public final class NpcDialogWindow implements org.bukkit.event.Listener {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final Pattern PLAIN_KEY = Pattern.compile("[A-Za-z0-9_\\-.]{1,64}");

    public enum Kind { QUEST, PERSONAL, MAIN, GAME, SMALL_TALK, STORY, RUMOR, ACTION, CLOSE }

    /** Metadata a confirming console command sets on the player (see {@link NpcDialogs.Action#ack()}). */
    public static final String ACK_KEY = "calamity_cmd_ok";

    /** Payload of the greyed-out talk button. */
    static final String DONE = "done";

    public record Option(Kind kind, String label, String payload, String hint) {
        public Option(Kind kind, String label, String payload) {
            this(kind, label, payload, "");
        }
    }

    /** A quest this NPC is a control point of: its id and the text of the button. */
    public record QuestLine(String questId, String text, boolean ready, String hint) {
        public QuestLine(String questId, String text) {
            this(questId, text, true, "");
        }
    }

    private final LoveContracts plugin;
    private final NpcDialogs dialogs;

    public NpcDialogWindow(LoveContracts plugin, NpcDialogs dialogs) {
        this.plugin = plugin;
        this.dialogs = dialogs;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    /** The NPC a player has just opened a menu with: it greeted them and says goodbye when the menu closes. */
    private record Talk(String name, NpcDialogs.Entry entry, boolean greeted) { }

    /** When a player may be greeted by this NPC again: repeated clicks must not print a new hello every time. */
    private final java.util.Map<String, Long> helloUntil = new java.util.concurrent.ConcurrentHashMap<>();

    private final java.util.Map<java.util.UUID, Talk> talking = new java.util.concurrent.ConcurrentHashMap<>();

    private String speaker(NpcHandle npc, NpcDialogs.Entry entry) {
        return npc.name() != null && !npc.name().isBlank() ? MM.escapeTags(MM.stripTags(npc.name())) : entry.id();
    }

    private void say(Player player, String name, String line) {
        if (line == null || line.isBlank()) return;
        player.sendMessage(MM.deserialize("<gold>[" + name + "]</gold> <dark_gray>>></dark_gray> <gray>" + MM.escapeTags(line) + "</gray>"));
    }

    /** Chat greeting when the NPC's menu opens; remembered so the farewell follows when it closes. */
    private void greet(Player player, NpcHandle npc, NpcDialogs.Entry entry) {
        String name = speaker(npc, entry);
        String gate = player.getUniqueId() + ":" + entry.id();
        long now = System.currentTimeMillis();
        boolean first = helloUntil.getOrDefault(gate, 0L) <= now;
        if (first) {
            say(player, name, dialogs.pick(player.getUniqueId(), entry, "hello", dialogs.helloOf(entry)));
            helloUntil.put(gate, now + Math.max(0, plugin.getConfig().getInt("npc.hello-cooldown-seconds", 120)) * 1000L);
        }
        talking.put(player.getUniqueId(), new Talk(name, entry, first));
        // Nothing opened (the NPC had no menu for this player): nobody to say goodbye to.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && player.getOpenInventory().getTopInventory().getType() == org.bukkit.event.inventory.InventoryType.CRAFTING)
                talking.remove(player.getUniqueId());
        });
    }

    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
    public void onClose(org.bukkit.event.inventory.InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player) || !talking.containsKey(player.getUniqueId())) return;
        // Moving from one menu of the NPC to another also closes the first one: say goodbye only when none is left.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            if (player.getOpenInventory().getTopInventory().getType() != org.bukkit.event.inventory.InventoryType.CRAFTING) return;
            Talk talk = talking.remove(player.getUniqueId());
            if (talk != null && talk.greeted()) say(player, talk.name(), dialogs.pick(player.getUniqueId(), talk.entry(), "bye", dialogs.byeOf(talk.entry())));
        });
    }

    @org.bukkit.event.EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        talking.remove(event.getPlayer().getUniqueId());
        helloUntil.keySet().removeIf(k -> k.startsWith(event.getPlayer().getUniqueId() + ":"));
    }

    /**
     * The buttons in order: [QUEST] lines, main, game, small talk, close. The game button is left out when there is
     * no game for the NPC or LoveActivities is missing; the main button when the NPC has none.
     */
    public static List<Option> options(NpcDialogs.Entry entry, NpcDialogs.Labels labels, List<QuestLine> quests,
                                       boolean gamesAvailable, boolean smallTalkReady) {
        return options(entry, labels, quests, gamesAvailable, smallTalkReady, "", false, false);
    }

    /**
     * The same buttons with the relationship extras: {@code talkLabel} words the talk button by closeness tier (fixed, not random),
     * and a story button appears once the NPC knows the player well enough (greyed while it has nothing new to tell).
     */
    public static List<Option> options(NpcDialogs.Entry entry, NpcDialogs.Labels labels, List<QuestLine> quests,
                                       boolean gamesAvailable, boolean smallTalkReady, String talkLabel,
                                       boolean storyOffered, boolean storyReady) {
        return options(entry, labels, quests, gamesAvailable, smallTalkReady, talkLabel, storyOffered, storyReady, List.of());
    }

    /**
     * The buttons with the NPC's personal chains too (2026-11-30): offered only to a player the NPC knows well. A chain
     * the player cannot take now (another quest is running) is greyed out and says why.
     */
    public static List<Option> options(NpcDialogs.Entry entry, NpcDialogs.Labels labels, List<QuestLine> quests,
                                       boolean gamesAvailable, boolean smallTalkReady, String talkLabel,
                                       boolean storyOffered, boolean storyReady,
                                       List<me.lovelace.lovecontracts.npc.manager.NpcQuestManager.PersonalOffer> personalOffers) {
        return options(entry, labels, quests, gamesAvailable, smallTalkReady, talkLabel, storyOffered, storyReady, personalOffers, "");
    }

    /** {@code gameLockedBy} is the tier name the player still lacks for the game (blank = the game is open). */
    public static List<Option> options(NpcDialogs.Entry entry, NpcDialogs.Labels labels, List<QuestLine> quests,
                                       boolean gamesAvailable, boolean smallTalkReady, String talkLabel,
                                       boolean storyOffered, boolean storyReady,
                                       List<me.lovelace.lovecontracts.npc.manager.NpcQuestManager.PersonalOffer> personalOffers,
                                       String gameLockedBy) {
        List<Option> out = new ArrayList<>();
        // Always clickable: without the goods the NPC answers in the chat that they are not here yet.
        for (QuestLine q : quests) out.add(new Option(Kind.QUEST, labels.questPrefix() + q.text(), q.questId()));
        for (var offer : personalOffers) {
            out.add(offer.blocked()
                    ? new Option(Kind.PERSONAL, "[ЛИЧНОЕ] " + offer.name() + " (сначала завершите текущее поручение)", DONE)
                    : new Option(Kind.PERSONAL, "[ЛИЧНОЕ] " + offer.name(), offer.questId()));
        }
        if (entry.main() != NpcDialogs.Main.NONE && !entry.mainLabel().isBlank()) {
            out.add(new Option(Kind.MAIN, entry.mainLabel(), entry.main().name()));
        }
        if (!entry.game().isBlank() && gamesAvailable) {
            String gameLabel = entry.gameLabel().isBlank() ? labels.gameDefault() : entry.gameLabel();
            out.add(gameLockedBy == null || gameLockedBy.isBlank()
                    ? new Option(Kind.GAME, gameLabel, entry.game())
                    // Greyed, no click: this NPC plays only with someone it knows well (2026-12-12).
                    : new Option(Kind.GAME, gameLabel + " (с уровня «" + gameLockedBy + "»)", DONE));
        }
        // The talk button stays after a talk but is greyed out ("already talked") until the cooldown is over.
        String talk = talkLabel == null || talkLabel.isBlank() ? labels.smallTalk() : talkLabel;
        out.add(smallTalkReady ? new Option(Kind.SMALL_TALK, talk, "")
                : new Option(Kind.SMALL_TALK, labels.smallTalkDone(), DONE));
        if (storyOffered) {
            out.add(storyReady ? new Option(Kind.STORY, labels.story(), "")
                    : new Option(Kind.STORY, labels.storyDone(), DONE));
        }
        out.add(new Option(Kind.CLOSE, labels.close(), ""));
        return out;
    }

    /** NPC replies in the dialog body: quoted and in a calmer colour than the buttons. */
    private static Component speechText(String speech) {
        return MM.deserialize("<gray><italic>\u00ab" + MM.escapeTags(speech) + "\u00bb</italic></gray>");
    }

    /** Empty lines under the speech: they push the buttons down from the text towards the middle of the screen. */
    private Component spacer() {
        int lines = Math.max(0, Math.min(12, plugin.getConfig().getInt("npc.dialog-spacer-lines")));
        return Component.text(" \n".repeat(Math.max(1, lines)));
    }

    /** Player + NPC to the moment they may hear another story. */
    private final java.util.Map<String, Long> storyUntil = new java.util.concurrent.ConcurrentHashMap<>();
    /** Stories of an NPC a player already heard this session (indexes), so a story is not told twice in a row. */
    private final java.util.Map<String, java.util.Set<Integer>> heardStories = new java.util.concurrent.ConcurrentHashMap<>();

    /** The NPC's name without tags and without escaping (NpcRelations escapes it itself). */
    private String plainName(NpcHandle npc, NpcDialogs.Entry entry) {
        return npc.name() != null && !npc.name().isBlank() ? MM.stripTags(npc.name()) : entry.id();
    }

    private String speakerName(NpcHandle npc, NpcDialogs.Entry entry) {
        return npc.name() != null && !npc.name().isBlank() ? MM.escapeTags(MM.stripTags(npc.name())) : entry.id();
    }

    private void awardVisit(Player player, NpcHandle npc, String name) {
        var relations = plugin.getNpcRelations();
        if (relations != null && !relations.gainedToday(player.getUniqueId(), npc.key())) relations.award(player, npc.key(), name, "visit");
    }

    /** The line under the NPC's speech: how this NPC regards the player and what the next step needs. */
    private Component relationLine(Player player, NpcHandle npc, me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier tier) {
        var relations = plugin.getNpcRelations();
        if (relations == null) return Component.empty();
        int points = relations.points(player.getUniqueId(), npc.key());
        int next = me.lovelace.lovecontracts.npc.relation.NpcAffinity.nextThreshold(points, relations.thresholds());
        String progress = next < 0 ? "" : " <dark_gray>(" + points + "/" + next + ")</dark_gray>";
        return MM.deserialize("<dark_gray>Отношение: <gold>" + tier.label() + "</gold>" + progress);
    }

    private boolean storyReady(Player player, NpcHandle npc) {
        if (dev.lovelace.lovecore.api.LoveCore.bypassing(player)) return true;
        Long until = storyUntil.get(player.getUniqueId() + ":" + npc.key());
        return until == null || until <= System.currentTimeMillis();
    }

    /**
     * The story button: the NPC tells a story it only tells to people this close (one the player has not heard yet),
     * or, when there is none, a rumour. Told in the chat; the button rests for a while afterwards.
     */
    private void story(Player player, NpcHandle npc, NpcDialogs.Entry entry) {
        if (!storyReady(player, npc)) return;
        var relations = plugin.getNpcRelations();
        var tier = relations == null ? me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.STRANGER : relations.tier(player, npc.key());
        if (!tier.atLeast(me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.ACQUAINTANCE)) return;
        var flavor = dialogs.flavorOf(entry);
        String memory = player.getUniqueId() + ":" + npc.key();
        var heard = heardStories.computeIfAbsent(memory, k -> java.util.concurrent.ConcurrentHashMap.newKeySet());
        var open = new ArrayList<Integer>();
        for (int i = 0; i < flavor.stories().size(); i++) {
            if (tier.atLeast(flavor.stories().get(i).tier()) && !heard.contains(i)) open.add(i);
        }
        List<String> lines;
        if (!open.isEmpty()) {
            int index = open.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(open.size()));
            heard.add(index);
            lines = flavor.stories().get(index).lines();
        } else {
            String rumor = dialogs.pick(player.getUniqueId(), entry, "rumor", flavor.rumors());
            if (rumor.isBlank()) return;
            lines = List.of(rumor);
        }
        long cooldown = Math.max(0, plugin.getConfig().getInt("npc.relations.story-cooldown-seconds", 90)) * 1000L;
        storyUntil.put(memory, System.currentTimeMillis() + cooldown);
        voice(player, entry);
        String name = speakerName(npc, entry);
        for (String line : lines) {
            player.sendMessage(MM.deserialize("<gold>[" + name + "]</gold> <dark_gray>>></dark_gray> <gray>" + MM.escapeTags(line) + "</gray>"));
        }
        if (relations != null) relations.award(player, npc.key(), plainName(npc, entry), "story");
    }

    private final java.util.Map<String, Long> rumorUntil = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, Integer> lastRumor = new java.util.concurrent.ConcurrentHashMap<>();

    /** Rumors the player may hear now: tier reached and, for a "news about an NPC" rumor, the NPC is still unknown to them. */
    private List<Integer> openRumors(Player player, NpcDialogs.Entry entry, me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier tier) {
        var all = dialogs.townRumors(entry);
        var open = new ArrayList<Integer>();
        for (int i = 0; i < all.size(); i++) {
            var rumor = all.get(i);
            if (!tier.atLeast(rumor.tier())) continue;
            if (rumor.requiresWanderer() && !wandererInTown()) continue;
            if (!rumor.unlessKnows().isBlank() && playerKnows(player, rumor.unlessKnows())) continue;
            open.add(i);
        }
        return open;
    }

    /**
     * Whether the player already knows an NPC kind: closeness of at least ACQUAINTANCE with any NPC matching the spec, or any
     * finished personal chain (2026-12-12, owner: a rumor about a person the player has met is not told to them).
     */
    private boolean playerKnows(Player player, String spec) {
        if (plugin.getNpcQuestManager().hasCompletedPersonal(player)) return true;
        var relations = plugin.getNpcRelations();
        var provider = dev.lovelace.lovecore.api.LoveCore.loveEssential(dev.lovelace.lovecore.api.npc.NpcProvider.class).orElse(null);
        if (relations == null || provider == null) return false;
        for (NpcHandle other : provider.all()) {
            if (plugin.getNpcQuestManager().matchesNpc(spec, other)
                    && relations.tier(player, other.key()).atLeast(me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.ACQUAINTANCE)) return true;
        }
        return false;
    }

    /** Whether LoveShops' wanderer is in town now (reflection, no hard dependency); any failure means "not proven", so false. */
    private static boolean wandererInTown() {
        var shops = Bukkit.getPluginManager().getPlugin("LoveShops");
        if (shops == null || !shops.isEnabled()) return false;
        try {
            Object manager = shops.getClass().getMethod("getWandererManager").invoke(shops);
            return manager != null && Boolean.TRUE.equals(manager.getClass().getMethod("isWandererActive").invoke(manager));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private boolean rumorReady(Player player, NpcHandle npc, NpcDialogs.Entry entry, me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier tier) {
        if (openRumors(player, entry, tier).isEmpty()) return false;
        if (dev.lovelace.lovecore.api.LoveCore.bypassing(player)) return true;
        Long until = rumorUntil.get(player.getUniqueId() + ":" + npc.key());
        return until == null || until <= System.currentTimeMillis();
    }

    /** "What is heard in town?": one rumor into the chat, a pause before the next; the deeper the acquaintance, the more it knows. */
    private void rumor(Player player, NpcHandle npc, NpcDialogs.Entry entry) {
        var relations = plugin.getNpcRelations();
        var tier = relations == null ? me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.STRANGER : relations.tier(player, npc.key());
        if (!rumorReady(player, npc, entry, tier)) return;
        var open = openRumors(player, entry, tier);
        String memory = player.getUniqueId() + ":" + npc.key();
        // Never the same rumor twice in a row while there is another to tell.
        Integer previous = lastRumor.get(memory);
        var choices = new ArrayList<>(open);
        if (choices.size() > 1) choices.remove(previous);
        int index = choices.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(choices.size()));
        lastRumor.put(memory, index);
        long cooldown = Math.max(0, plugin.getConfig().getInt("npc.relations.rumor-cooldown-seconds", 300)) * 1000L;
        rumorUntil.put(memory, System.currentTimeMillis() + cooldown);
        voice(player, entry);
        String name = speakerName(npc, entry);
        for (String line : dialogs.townRumors(entry).get(index).lines()) {
            player.sendMessage(MM.deserialize("<gold>[" + name + "]</gold> <dark_gray>>></dark_gray> <gray>" + MM.escapeTags(line) + "</gray>"));
        }
        if (relations != null) relations.award(player, npc.key(), plainName(npc, entry), "story");
    }

    /** Player + NPC to the moment they may chat again. */
    private final java.util.Map<String, Long> smallTalkUntil = new java.util.concurrent.ConcurrentHashMap<>();

    private boolean smallTalkReady(Player player, NpcDialogs.Entry entry) {
        if (dev.lovelace.lovecore.api.LoveCore.bypassing(player)) return true;
        Long until = smallTalkUntil.get(player.getUniqueId() + ":" + entry.id());
        return until == null || until <= System.currentTimeMillis();
    }

    /**
     * "How are you?": the NPC answers once in the chat and the window closes (no flicker of a reopened dialog). The
     * button then disappears from this NPC's window for a while, so the line cannot be farmed or used to flood the chat.
     */
    private void smallTalk(Player player, NpcHandle npc, NpcDialogs.Entry entry) {
        if (!smallTalkReady(player, entry)) return;
        long cooldown = Math.max(0, plugin.getConfig().getInt("npc.small-talk-cooldown-seconds")) * 1000L;
        smallTalkUntil.put(player.getUniqueId() + ":" + entry.id(), System.currentTimeMillis() + cooldown);
        var relations = plugin.getNpcRelations();
        var flavor = dialogs.flavorOf(entry);
        // A friend sometimes says something it would not tell a stranger.
        boolean friend = relations != null && relations.tier(player, npc.key()).atLeast(me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.FRIEND)
                && !flavor.friendTalk().isEmpty() && java.util.concurrent.ThreadLocalRandom.current().nextBoolean();
        String line = friend ? dialogs.pick(player.getUniqueId(), entry, "friend-talk", flavor.friendTalk())
                : dialogs.pick(player.getUniqueId(), entry, "talk", entry.smallTalk());
        if (line.isBlank()) return;
        voice(player, entry);
        if (relations != null) relations.award(player, npc.key(), plainName(npc, entry), "small-talk");
        chatterbox(player, entry);
        String name = npc.name() != null && !npc.name().isBlank() ? MM.escapeTags(MM.stripTags(npc.name())) : entry.id();
        player.sendMessage(MM.deserialize("<gold>[" + name + "]</gold> <dark_gray>>></dark_gray> <gray>" + MM.escapeTags(line) + "</gray>"));
    }

    /** Dialog entries each player has talked to today, with the day they belong to (the server's local date). */
    private record DayTalks(java.time.LocalDate day, java.util.Set<String> entries) { }

    private final java.util.Map<java.util.UUID, DayTalks> talkedToday = new java.util.concurrent.ConcurrentHashMap<>();

    /** Secret: every kind of NPC that has a dialog was asked "how are you?" within one day (at least three kinds exist). */
    private void chatterbox(Player player, NpcDialogs.Entry entry) {
        var today = java.time.LocalDate.now();
        var talks = talkedToday.compute(player.getUniqueId(),
                (id, old) -> old == null || !old.day().equals(today) ? new DayTalks(today, java.util.concurrent.ConcurrentHashMap.newKeySet()) : old);
        talks.entries().add(entry.id());
        var all = dialogs.entries();
        if (all.size() >= 3 && all.stream().allMatch(e -> talks.entries().contains(e.id())))
            me.lovelace.lovecontracts.integration.SecretsBridge.discover(player, "chatterbox");
    }

    /** Forgets the talk timers of a player who left. */
    public void forget(java.util.UUID player) {
        // The "already talked" pause survives a relog (2026-12-14): leaving and coming back must not hand out a second talk.
        // Only entries that have already run out are dropped, so the map does not grow with every visitor.
        long now = System.currentTimeMillis();
        smallTalkUntil.entrySet().removeIf(e -> e.getKey().startsWith(player + ":") && e.getValue() <= now);
        // Today's talks stay (a relog must not reset the day); a record of an earlier day is dropped.
        talkedToday.computeIfPresent(player, (id, talks) -> talks.day().equals(java.time.LocalDate.now()) ? talks : null);
        storyUntil.keySet().removeIf(k -> k.startsWith(player + ":"));
        heardStories.keySet().removeIf(k -> k.startsWith(player + ":"));
        rumorUntil.keySet().removeIf(k -> k.startsWith(player + ":"));
        lastRumor.keySet().removeIf(k -> k.startsWith(player + ":"));
    }

    /** The NPC's own sound when the window opens or it talks (config: sound, sound-pitch per NPC). */
    private void voice(Player player, NpcDialogs.Entry entry) {
        if (entry.sound().isEmpty()) return;
        try {
            player.playSound(player.getLocation(), org.bukkit.Sound.valueOf(entry.sound().toUpperCase(java.util.Locale.ROOT)),
                    0.8f, entry.pitch());
        } catch (IllegalArgumentException unknown) {
            // a typo in the config must not break the window
        }
    }

    private boolean gamesAvailable() {
        return Bukkit.getPluginManager().isPluginEnabled("LoveActivities");
    }

    /** Opens the window; {@code line} is what the NPC says, or null for a fresh greeting. */
    public void open(Player player, NpcHandle npc, NpcDialogs.Entry entry, List<QuestLine> quests, String line) {
        if (player == null || !player.isOnline() || npc == null) return;
        String speech = line != null ? line : dialogs.pick(player.getUniqueId(), entry, "greeting", entry.greetings());
        String name = npc.name() != null && !npc.name().isBlank() ? MM.escapeTags(MM.stripTags(npc.name())) : entry.id();
        var relations = plugin.getNpcRelations();
        // Coming to talk to an NPC again on a new day is the first thing that warms it up: counted before the tier is read,
        // so the window already shows the new tier and its buttons.
        if (line == null && relations != null) awardVisit(player, npc, plainName(npc, entry));
        var tier = relations == null ? me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.STRANGER : relations.tier(player, npc.key());
        var flavor = dialogs.flavorOf(entry);
        boolean storyOffered = tier.atLeast(me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.ACQUAINTANCE)
                && (!flavor.stories().isEmpty() || !flavor.rumors().isEmpty());
        List<Option> options = options(entry, dialogs.labels(), quests.size() > 3 ? quests.subList(0, 3) : quests, gamesAvailable(),
                smallTalkReady(player, entry), NpcDialogs.talkLabelFor(flavor.talkLabels(), tier),
                storyOffered, storyReady(player, npc),
                plugin.getNpcQuestManager().personalOffers(player, npc, tier).stream().limit(2).toList(),
                tier.atLeast(dialogs.gameTier(entry)) ? "" : dialogs.gameTier(entry).label());

        // The rumors button (the herald): greyed while the NPC has nothing new, no click then.
        String rumorLabel = dialogs.rumorLabel(entry);
        if (!rumorLabel.isBlank()) {
            var withRumor = new ArrayList<>(options);
            int close = withRumor.size() - 1;
            withRumor.add(Math.max(0, close), rumorReady(player, npc, entry, tier)
                    ? new Option(Kind.RUMOR, rumorLabel, "")
                    : new Option(Kind.RUMOR, dialogs.labels().storyDone(), DONE));
            options = withRumor;
        }

        // Custom buttons of the entry (npc_dialogs.yml "actions:"): before "close"; greyed while the player is not close enough.
        var customActions = dialogs.actions(entry);
        if (!customActions.isEmpty()) {
            var withActions = new ArrayList<>(options);
            int at = Math.max(0, withActions.size() - 1);
            for (var custom : customActions) {
                withActions.add(at++, tier.atLeast(custom.tier())
                        ? new Option(Kind.ACTION, custom.label() + taxNote(player, custom), custom.id())
                        : new Option(Kind.ACTION, custom.label() + " (с уровня «" + custom.tier().label() + "»)", DONE));
            }
            options = withActions;
        }

        var callbackOptions = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(5)).build();
        List<ActionButton> buttons = new ArrayList<>();
        for (Option option : options) {
            if ((option.kind() == Kind.SMALL_TALK || option.kind() == Kind.STORY || option.kind() == Kind.PERSONAL || option.kind() == Kind.GAME || option.kind() == Kind.RUMOR || option.kind() == Kind.ACTION) && DONE.equals(option.payload())) {
                // No callback: pressing it only closes the window, nothing is said.
                buttons.add(ActionButton.create(MM.deserialize("<dark_gray>" + MM.escapeTags(option.label())), null, 260, null));
                continue;
            }
            buttons.add(ActionButton.create(MM.deserialize(option.kind() == Kind.QUEST || option.kind() == Kind.PERSONAL
                            ? "<gold>" + MM.escapeTags(option.label()) : "<white>" + MM.escapeTags(option.label())),
                    null, 260, DialogAction.customClick((response, audience) -> {
                        if (!(audience instanceof Player actor) || !actor.getUniqueId().equals(player.getUniqueId())
                                || !plugin.isEnabled()) return;
                        Bukkit.getScheduler().runTask(plugin, () -> act(actor, npc, entry, quests, option));
                    }, callbackOptions)));
        }
        if (line == null) voice(player, entry);
        player.showDialog(Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(MM.deserialize("<gold>" + name + "</gold>")).pause(false).canCloseWithEscape(true)
                        .body(List.of(DialogBody.plainMessage(speechText(speech), 280), DialogBody.plainMessage(relationLine(player, npc, tier), 280),
                                DialogBody.plainMessage(spacer(), 280)))
                        .build())
                .type(DialogType.multiAction(buttons, null, 1))));
    }

    private void act(Player player, NpcHandle npc, NpcDialogs.Entry entry, List<QuestLine> quests, Option option) {
        if (!player.isOnline()) return;
        switch (option.kind()) {
            case QUEST -> plugin.getNpcQuestManager().openNpcInteraction(player, option.payload());
            case MAIN -> {
                greet(player, npc, entry);
                if (entry.main() == NpcDialogs.Main.BOARD) plugin.getContractBoard().open(player);
                else plugin.getNpcQuestManager().replayOrdinaryClick(player, npc);
            }
            case GAME -> confirmGame(player, npc, entry);
            case SMALL_TALK -> smallTalk(player, npc, entry);
            case STORY -> story(player, npc, entry);
            case RUMOR -> rumor(player, npc, entry);
            case PERSONAL -> plugin.getNpcQuestManager().openNpcInteraction(player, option.payload());
            case ACTION -> action(player, npc, entry, option.payload());
            case CLOSE -> {
            }
        }
    }

    /** One daemon thread for the grant table: claim and release of one player must keep their order. */
    private static final java.util.concurrent.ExecutorService GRANTS = java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "lovecontracts-dialog-grants");
        thread.setDaemon(true);
        return thread;
    });

    /** A custom button: checks the tier, then runs it at once or, for a one-time grant, after the grant row is written. */
    private void action(Player player, NpcHandle npc, NpcDialogs.Entry entry, String id) {
        var action = dialogs.actions(entry).stream().filter(a -> a.id().equals(id)).findFirst().orElse(null);
        if (action == null) return;
        var relations = plugin.getNpcRelations();
        var tier = relations == null ? me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.STRANGER : relations.tier(player, npc.key());
        if (!tier.atLeast(action.tier())) return;
        String speaker = speakerName(npc, entry);
        if (action.once().isBlank()) {
            runAction(player, speaker, action);
            return;
        }
        java.util.UUID uuid = player.getUniqueId();
        GRANTS.execute(() -> {
            boolean first;
            try (var c = plugin.getDatabase().getConnection()) {
                // Row first, hand-out second: a crash in between loses the grant, it never doubles it.
                first = me.lovelace.lovecontracts.npc.storage.DialogGrantStorage.claim(c, uuid, action.once(), System.currentTimeMillis());
            } catch (java.sql.SQLException error) {
                plugin.getLogger().warning("NPC dialog grant " + action.once() + " not written: " + error.getMessage());
                return;
            }
            try {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!first) {
                        Player live = Bukkit.getPlayer(uuid);
                        if (live != null) say(live, speaker, action.onceSay().isBlank() ? "Это ты уже получал." : action.onceSay());
                        return;
                    }
                    Player live = Bukkit.getPlayer(uuid);
                    if (live == null || !runAction(live, speaker, action)) releaseGrant(uuid, action.once());
                });
            } catch (org.bukkit.plugin.IllegalPluginAccessException disabling) {
                // The server is stopping: the hand-out will not happen, so the row must not stay behind.
                releaseGrantNow(uuid, action.once());
            }
        });
    }

    private void releaseGrant(java.util.UUID uuid, String key) {
        GRANTS.execute(() -> releaseGrantNow(uuid, key));
    }

    private void releaseGrantNow(java.util.UUID uuid, String key) {
        try (var c = plugin.getDatabase().getConnection()) {
            me.lovelace.lovecontracts.npc.storage.DialogGrantStorage.release(c, uuid, key);
        } catch (java.sql.SQLException error) {
            plugin.getLogger().warning("NPC dialog grant " + key + " not released: " + error.getMessage());
        }
    }

    /** The label is written by the owner with the base price; the tax on top is added here, so the button does not lie. */
    private static String taxNote(Player player, NpcDialogs.Action action) {
        var economy = dev.lovelace.lovecore.api.LoveCore.service(dev.lovelace.lovecore.api.economy.LoveEconomy.class).orElse(null);
        if (economy == null || action.price().isBlank()) return "";
        try {
            long base = Math.max(0L, economy.parse(action.price()));
            long taxed = NpcTax.apply(player.getUniqueId(), base);
            // the label is shown as plain text: drop the MiniMessage colour tags of the coin format
            return taxed == base ? "" : " · с налогом " + CoinFormat.format(economy, taxed).replaceAll("<[^>]+>", "");
        } catch (RuntimeException unreadable) {
            return ""; // runAction logs the bad price when the button is clicked
        }
    }

    /**
     * Charges the price (real coins: bypass does not lift it), runs the console command and tells the answer. A command that
     * did not run gives the coins back. Main thread; false means nothing was handed out.
     */
    private boolean runAction(Player player, String speaker, NpcDialogs.Action action) {
        var economy = dev.lovelace.lovecore.api.LoveCore.service(dev.lovelace.lovecore.api.economy.LoveEconomy.class).orElse(null);
        long price = 0;
        if (!action.price().isBlank()) {
            if (economy == null) {
                say(player, speaker, "Сейчас я не могу взять плату. Приходи позже.");
                return false;
            }
            try {
                price = NpcTax.apply(player.getUniqueId(), Math.max(0L, economy.parse(action.price())));
            } catch (RuntimeException unreadable) {
                plugin.getLogger().warning("NPC dialog action " + action.id() + ": price '" + action.price() + "' is not readable");
                return false;
            }
            if (price > 0 && (!economy.has(player, price) || !economy.charge(player, price))) {
                say(player, speaker, "Тебе не хватает монет.");
                return false;
            }
        }
        if (action.ack()) consumeAck(player);
        boolean ran;
        try {
            ran = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), action.command().replace("%player%", player.getName()));
        } catch (RuntimeException error) {
            plugin.getLogger().warning("NPC dialog action " + action.id() + " failed: " + error);
            ran = false;
        }
        // dispatchCommand only says the command exists; a refusal (offline target, wrong time, a bad argument) still returns true.
        if (ran && action.ack()) ran = consumeAck(player);
        if (!ran) {
            if (price > 0 && economy != null) economy.give(player, price);
            say(player, speaker, "Не получилось. Попробуй позже.");
            return false;
        }
        say(player, speaker, action.say());
        return true;
    }

    /** Reads and clears the confirmation set by another plugin's command (the dispatch is synchronous, so it is reliable). */
    static boolean consumeAck(Player player) {
        boolean found = false;
        for (var value : List.copyOf(player.getMetadata(ACK_KEY))) {
            found = true;
            if (value.getOwningPlugin() != null) player.removeMetadata(ACK_KEY, value.getOwningPlugin());
        }
        return found;
    }

    /** A game with an NPC never starts on one click: the confirm menu says who plays what first. */
    private void confirmGame(Player player, NpcHandle npc, NpcDialogs.Entry entry) {
        if (!gamesAvailable()) {
            playGame(player, npc, entry); // says that games are unavailable
            return;
        }
        // A paid game is confirmed by LoveActivities' own bet window, so a second confirm here would be a duplicate.
        if (!GameLaunch.needsDrawnConfirm(entry.gameBet())) {
            playGame(player, npc, entry);
            return;
        }
        String label = entry.gameLabel().isBlank() ? dialogs.labels().gameDefault() : entry.gameLabel();
        var lines = new ArrayList<String>();
        lines.add("<dark_gray>Игра с NPC");
        lines.add("  <white>" + MM.escapeTags(speaker(npc, entry)));
        lines.add("");
        lines.add("<dark_gray>\u25aa <gray>Что произойдёт:");
        lines.add("  <gray>" + MM.escapeTags(label) + ", игра начнётся сразу");
        lines.add("");
        lines.add("<green>ЛКМ <dark_gray>\u2014 <gray>начать игру");
        plugin.getContractBoard().confirmCustom(player, "<green>Начать игру", lines,
                () -> playGame(player, npc, entry), () -> { });
    }

    /** Starts the game through LoveActivities' /activities npc, allowed only inside this short metadata window. */
    private void playGame(Player player, NpcHandle npc, NpcDialogs.Entry entry) {
        if (!gamesAvailable()) {
            player.sendMessage(MM.deserialize("<yellow>" + MM.escapeTags(dialogs.labels().noGamePlugin()) + "</yellow>"));
            return;
        }
        String key = npc.key();
        if (key == null || !PLAIN_KEY.matcher(key).matches()) return;
        player.setMetadata("npc_play_until", new FixedMetadataValue(plugin, System.currentTimeMillis() + 5_000L));
        try {
            player.performCommand(GameLaunch.command(key, entry.game(), entry.gameBet()));
        } finally {
            player.removeMetadata("npc_play_until", plugin);
        }
    }
}
