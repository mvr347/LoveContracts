package me.lovelace.lovecontracts.npc.dialog;

import me.lovelace.lovecontracts.npc.dialog.NpcDialogWindow.Kind;
import me.lovelace.lovecontracts.npc.dialog.NpcDialogWindow.QuestLine;
import me.lovelace.lovecontracts.util.ClickGate;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class NpcDialogsTest {
    private static final Set<String> GAMES = Set.of("BLACKJACK", "DICE", "RPS", "GWENT", "CARDS", "CHESS", "");

    private NpcDialogs bundled() {
        var in = getClass().getClassLoader().getResourceAsStream("npc_dialogs.yml");
        assertNotNull(in);
        return NpcDialogs.load(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
    }

    @Test
    void everyNpcHasKeyButtonsAndEnoughVariedLines() {
        var dialogs = bundled();
        assertTrue(dialogs.entries().size() >= 10, "contractor plus the nine other NPCs");
        Set<String> keys = new HashSet<>();
        for (var e : dialogs.entries()) {
            assertTrue(keys.add(e.key()), "unique key " + e.key());
            assertTrue(GAMES.contains(e.game()), e.id() + " game " + e.game());
            assertFalse(e.mainLabel().isBlank(), e.id());
            assertTrue(e.greetings().size() >= 3, e.id() + " greetings");
            assertTrue(e.smallTalk().size() >= 6, e.id() + " small talk");
            assertEquals(e.smallTalk().size(), new HashSet<>(e.smallTalk()).size(), e.id() + " no duplicate lines");
            assertEquals(NpcDialogs.Main.BOARD == e.main(), e.id().equals("contractor"), "only the contractor opens the board");
        }
    }

    @Test
    void commonHelloAndByeLinesAreVariedAndAvailableToEveryNpc() {
        var dialogs = bundled();
        var entry = dialogs.entries().iterator().next();
        assertTrue(dialogs.helloOf(entry).size() >= 10, "many hello variants");
        assertTrue(dialogs.byeOf(entry).size() >= 10, "many bye variants");
        assertEquals(dialogs.helloOf(entry).size(), new HashSet<>(dialogs.helloOf(entry)).size(), "no duplicates");
    }

    @Test
    void aPlayerNeverGetsTheSameLineTwiceInARow() {
        var dialogs = bundled();
        var entry = dialogs.entries().iterator().next();
        UUID player = UUID.randomUUID();
        String previous = null;
        for (int i = 0; i < 200; i++) {
            String line = dialogs.pick(player, entry, "talk", entry.smallTalk());
            assertNotEquals(previous, line);
            previous = line;
        }
    }

    @Test
    void theQuestButtonIsFirstAndTheOptionsKeepTheirOrder() {
        var dialogs = bundled();
        var hunter = dialogs.entries().stream().filter(e -> e.id().equals("hunter")).findFirst().orElseThrow();
        var withQuest = NpcDialogWindow.options(hunter, dialogs.labels(), List.of(new QuestLine("q1", "Принести шкуры")), true, true);
        assertEquals(Kind.QUEST, withQuest.get(0).kind());
        assertEquals("[ЗАДАНИЕ] Принести шкуры", withQuest.get(0).label());
        assertEquals(List.of(Kind.QUEST, Kind.MAIN, Kind.GAME, Kind.SMALL_TALK, Kind.CLOSE),
                withQuest.stream().map(NpcDialogWindow.Option::kind).toList());
        assertEquals("Просмотреть доску", withQuest.get(1).label());

        var cooling = NpcDialogWindow.options(hunter, dialogs.labels(), List.of(), true, false);
        var talk = cooling.stream().filter(o -> o.kind() == Kind.SMALL_TALK).findFirst().orElseThrow();
        assertEquals("Вы уже поговорили", talk.label(), "the talk button stays but says it is done");

        var plain = NpcDialogWindow.options(hunter, dialogs.labels(), List.of(), false, true);
        assertEquals(List.of(Kind.MAIN, Kind.SMALL_TALK, Kind.CLOSE), plain.stream().map(NpcDialogWindow.Option::kind).toList(),
                "no quest button without a quest, no game button without LoveActivities");
    }

    @Test
    void spammedClicksAndRepeatedLinesAreDropped() {
        var gate = new ClickGate();
        UUID p = UUID.randomUUID();
        assertTrue(gate.allowClick(p, "npc", 1000, 600));
        assertFalse(gate.allowClick(p, "npc", 1200, 600));
        assertFalse(gate.allowClick(p, "npc", 1500, 600), "holding the click keeps it muted");
        assertTrue(gate.allowClick(p, "other", 1500, 600), "another NPC is independent");
        assertTrue(gate.allowClick(p, "npc", 2500, 600));

        assertTrue(gate.allowLine(p, "loading", 0, 4000));
        assertFalse(gate.allowLine(p, "loading", 1000, 4000));
        assertTrue(gate.allowLine(p, "other line", 1500, 4000));
        assertTrue(gate.allowLine(p, "loading", 2000, 4000), "a different line in between lets it through");
        assertFalse(gate.allowLine(p, "loading", 2500, 4000));
        assertTrue(gate.allowLine(p, "loading", 7000, 4000), "the window passes");
    }

    @Test
    void extraLinesReachAServerThatKeptItsOldFileUnlessItOptsOut() {
        var in = getClass().getClassLoader().getResourceAsStream("npc_dialogs.yml");
        var defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        var old = new YamlConfiguration();
        old.set("common.hello", List.of("Привет"));
        old.set("common.bye", List.of("Пока"));
        old.set("npcs.contractor.key", "@contractor");
        old.set("npcs.contractor.greetings", List.of("Старое"));
        old.set("npcs.contractor.small-talk", List.of("Старая болтовня"));
        old.set("npcs.hunter.key", "@actor:hunter");
        old.set("npcs.hunter.greetings", List.of("Охота"));
        old.set("npcs.hunter.small-talk", List.of("Следы"));
        old.set("npcs.hunter.more-greetings", List.of());
        var dialogs = NpcDialogs.loadMerged(old, defaults);
        var contractor = dialogs.entries().stream().filter(e -> e.id().equals("contractor")).findFirst().orElseThrow();
        var hunter = dialogs.entries().stream().filter(e -> e.id().equals("hunter")).findFirst().orElseThrow();
        assertTrue(contractor.greetings().contains("Старое") && contractor.greetings().size() > 3, "own line kept, extras added");
        assertTrue(contractor.smallTalk().size() > 5);
        assertEquals(List.of("Охота"), hunter.greetings(), "the server opted out of extra greetings");
        assertTrue(hunter.smallTalk().size() > 1, "small talk extras still added");
        assertTrue(dialogs.helloOf(contractor).size() > 1, "common extras added");
    }

    @Test
    void bundledFlavorHasLabelsRumorsAndStoriesForEveryTier() {
        var dialogs = bundled();
        var entry = dialogs.entries().stream().filter(e -> e.id().equals("contractor")).findFirst().orElseThrow();
        var flavor = dialogs.flavorOf(entry);
        assertEquals(4, flavor.talkLabels().size(), "one wording of the talk button per closeness tier");
        assertTrue(flavor.rumors().size() >= 10);
        assertTrue(flavor.friendTalk().size() >= 8);
        var tiers = new HashSet<>();
        for (var story : flavor.stories()) tiers.add(story.tier());
        assertEquals(3, tiers.size(), "a story for acquaintances, friends and close friends");
    }

    @Test
    void anOldServerFileGetsTheNewPoolsFromTheBundledOneKeyByKey() {
        var in = getClass().getClassLoader().getResourceAsStream("npc_dialogs.yml");
        var defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        var old = new YamlConfiguration();
        old.set("npcs.hunter.key", "@actor:hunter");
        old.set("npcs.hunter.greetings", List.of("Охота"));
        old.set("npcs.hunter.small-talk", List.of("Следы"));
        old.set("npcs.hunter.rumors", List.of("Только мой слух")); // the server's own rumours stay
        var dialogs = NpcDialogs.loadMerged(old, defaults);
        var hunter = dialogs.entries().stream().filter(e -> e.id().equals("hunter")).findFirst().orElseThrow();
        var flavor = dialogs.flavorOf(hunter);
        assertEquals(3, flavor.stories().size(), "stories come from the bundled file");
        assertTrue(flavor.rumors().contains("Только мой слух"));
        assertEquals(4, flavor.talkLabels().size(), "the common wordings come from the bundled file");
    }

    @Test
    void storyButtonShowsOnlyWhenOfferedAndRestsWhenNothingIsNew() {
        var dialogs = bundled();
        var hunter = dialogs.entries().stream().filter(e -> e.id().equals("hunter")).findFirst().orElseThrow();
        var plain = NpcDialogWindow.options(hunter, dialogs.labels(), List.of(), true, true, "Что нового?", false, false);
        assertTrue(plain.stream().noneMatch(o -> o.kind() == Kind.STORY));
        assertTrue(plain.stream().anyMatch(o -> o.kind() == Kind.SMALL_TALK && o.label().equals("Что нового?")));
        var offered = NpcDialogWindow.options(hunter, dialogs.labels(), List.of(), true, true, "", true, true);
        assertTrue(offered.stream().anyMatch(o -> o.kind() == Kind.STORY && !"done".equals(o.payload())));
        var resting = NpcDialogWindow.options(hunter, dialogs.labels(), List.of(), true, true, "", true, false);
        assertTrue(resting.stream().anyMatch(o -> o.kind() == Kind.STORY && "done".equals(o.payload())));
    }

    @Test
    void duelistAndFeudalPlayOnlyWithAFriendAndTheButtonSaysWhy() {
        var dialogs = bundled();
        for (String id : List.of("duelist", "feudal")) {
            var entry = dialogs.entries().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
            assertEquals(me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.FRIEND, dialogs.gameTier(entry), id);
            var locked = NpcDialogWindow.options(entry, dialogs.labels(), List.of(), true, true, "", false, false, List.of(), "Приятель");
            var game = locked.stream().filter(o -> o.kind() == Kind.GAME).findFirst().orElseThrow();
            assertEquals("done", game.payload(), "a locked game button has no action");
            assertTrue(game.label().contains("Приятель"));
            var open = NpcDialogWindow.options(entry, dialogs.labels(), List.of(), true, true, "", false, false, List.of(), "");
            assertEquals("CHESS", open.stream().filter(o -> o.kind() == Kind.GAME).findFirst().orElseThrow().payload());
        }
        var hunter = dialogs.entries().stream().filter(e -> e.id().equals("hunter")).findFirst().orElseThrow();
        assertEquals(me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.STRANGER, dialogs.gameTier(hunter), "no gate by default");
    }

    @Test
    void heraldHasRumorsAndTheWandererNewsNeedsThePresenceAndAnUnknownWanderer() {
        var dialogs = bundled();
        var herald = dialogs.entries().stream().filter(e -> e.id().equals("herald")).findFirst().orElseThrow();
        assertFalse(dialogs.rumorLabel(herald).isBlank());
        var rumors = dialogs.townRumors(herald);
        assertTrue(rumors.stream().anyMatch(r -> r.tier() == me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.STRANGER));
        var news = rumors.stream().filter(me.lovelace.lovecontracts.npc.dialog.NpcDialogs.TownRumor::requiresWanderer).findFirst().orElseThrow();
        assertEquals("@tag:loveshops_type=wanderer", news.unlessKnows());
        var hunter = dialogs.entries().stream().filter(e -> e.id().equals("hunter")).findFirst().orElseThrow();
        assertTrue(dialogs.rumorLabel(hunter).isBlank(), "only the herald spreads rumors");
    }

    @Test
    void talkButtonWordingDependsOnTierAndNeverChangesBetweenOpenings() {
        var tiers = me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.values();
        List<String> labels = List.of("Как дела?", "Что нового?", "Как жизнь?", "Давно не виделись");
        for (int i = 0; i < tiers.length; i++) {
            String first = NpcDialogs.talkLabelFor(labels, tiers[i]);
            for (int again = 0; again < 20; again++) assertEquals(first, NpcDialogs.talkLabelFor(labels, tiers[i]));
            assertEquals(labels.get(i), first);
        }
        assertEquals("Как дела?", NpcDialogs.talkLabelFor(List.of("Как дела?"), tiers[tiers.length - 1]), "a short list repeats its last line");
        assertEquals("", NpcDialogs.talkLabelFor(List.of(), tiers[0]));
    }

    private static YamlConfiguration bundledYaml() {
        var in = NpcDialogsTest.class.getClassLoader().getResourceAsStream("npc_dialogs.yml");
        return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    @Test
    void meteorologistHasPaidGameAndOneTimeSealButtons() {
        var dialogs = bundled();
        var entry = dialogs.entries().stream().filter(e -> e.id().equals("astrologer")).findFirst().orElseThrow();
        var actions = dialogs.actions(entry);
        assertEquals(List.of("sky", "sky-game", "seal-meteor", "seal-rift"), actions.stream().map(NpcDialogs.Action::id).toList());
        var sky = actions.get(0);
        assertFalse(sky.price().isBlank(), "listening to the sky is paid");
        assertTrue(sky.command().startsWith("calamity meteorologist paid"));
        assertTrue(actions.get(1).price().isBlank(), "starting a game is free once it is open");
        for (var seal : actions.subList(2, 4)) {
            assertEquals(me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.CLOSE, seal.tier(), "the seal is for the top tier only");
            assertEquals("meteorologist-seal", seal.once(), "both seals share one grant: once in total");
            assertTrue(seal.command().startsWith("calamity ritual give %player% "));
        }
        for (var action : actions) assertTrue(action.command().contains("%player%"), action.id());
        // These two take coins or a one-time grant, so they must confirm success; the free game start does not need to.
        for (var action : actions)
            assertEquals(!action.id().equals("sky-game"), action.ack(), "ack of " + action.id());
        assertEquals(actions.size(), actions.stream().map(NpcDialogs.Action::id).distinct().count(), "ids are unique: the click finds the action by id");
    }

    @Test
    void oldAstrologerFileFindsTheRetaggedNpcAndGetsTheNewButtons() {
        var old = new YamlConfiguration();
        old.set("npcs.astrologer.key", "@tag:calamity-role=astrologer");
        old.set("npcs.astrologer.greetings", List.of("Старое"));
        old.set("npcs.astrologer.small-talk", List.of("Старая болтовня"));
        var dialogs = NpcDialogs.loadMerged(old, bundledYaml());
        var entry = dialogs.entries().stream().filter(e -> e.id().equals("astrologer")).findFirst().orElseThrow();
        assertEquals("@tag:calamity-role=meteorologist|@tag:calamity-role=astrologer", entry.key(),
                "the old tag still matches until the retag is saved, and the new one after it");
        assertEquals(4, dialogs.actions(entry).size(), "an old file has no actions: the bundled ones apply");
        assertEquals(1, dialogs.entries().stream().filter(e -> e.key().contains("calamity-role")).count(),
                "one entry for the NPC: the chatterbox secret would wait for a second one forever");
    }

    @Test
    void ownerActionsOfAnOldFileAreNotReplaced() {
        var old = new YamlConfiguration();
        old.set("npcs.astrologer.key", "@tag:calamity-role=meteorologist");
        old.set("npcs.astrologer.greetings", List.of("Старое"));
        old.set("npcs.astrologer.small-talk", List.of("Старая болтовня"));
        old.set("npcs.astrologer.actions", List.of(java.util.Map.of("id", "mine", "label", "Моя кнопка", "command", "say hi %player%")));
        var dialogs = NpcDialogs.loadMerged(old, bundledYaml());
        var entry = dialogs.entries().stream().filter(e -> e.id().equals("astrologer")).findFirst().orElseThrow();
        assertEquals(List.of("mine"), dialogs.actions(entry).stream().map(NpcDialogs.Action::id).toList());
    }

    @Test
    void brokenActionsAreSkippedNotFatal() {
        var yaml = new YamlConfiguration();
        yaml.set("npcs.a.key", "@actor:a");
        yaml.set("npcs.a.actions", List.of(
                java.util.Map.of("id", "no-command", "label", "x"),
                java.util.Map.of("label", "no id", "command", "say"),
                java.util.Map.of("id", "ok", "label", "Ок", "command", "say %player%", "tier", "typo")));
        var dialogs = NpcDialogs.load(yaml);
        var entry = dialogs.entries().iterator().next();
        assertEquals(List.of("ok"), dialogs.actions(entry).stream().map(NpcDialogs.Action::id).toList());
        assertEquals(me.lovelace.lovecontracts.npc.relation.NpcAffinity.Tier.STRANGER, dialogs.actions(entry).get(0).tier(), "a misspelt tier means anyone");
    }
}
