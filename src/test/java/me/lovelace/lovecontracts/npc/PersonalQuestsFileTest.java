package me.lovelace.lovecontracts.npc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import me.lovelace.lovecontracts.npc.dialog.NpcDialogWindow;
import me.lovelace.lovecontracts.npc.dialog.NpcDialogWindow.Kind;
import me.lovelace.lovecontracts.npc.dialog.NpcDialogs;
import me.lovelace.lovecontracts.npc.manager.NpcQuestManager.PersonalOffer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class PersonalQuestsFileTest {
    private static YamlConfiguration bundled(String name) {
        var in = PersonalQuestsFileTest.class.getClassLoader().getResourceAsStream(name);
        assertNotNull(in, name);
        return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    @Test
    void everyPersonalChainIsOneTimeAndTiedToAnActorWithSeveralSteps() {
        var quests = bundled("npc_personal.yml").getConfigurationSection("npc_quests");
        assertNotNull(quests);
        var stories = bundled("npc_stories.yml").getConfigurationSection("npc_quests");
        assertTrue(quests.getKeys(false).size() >= 5);
        for (String id : quests.getKeys(false)) {
            var q = quests.getConfigurationSection(id);
            assertTrue(q.getString("npc-key", "").startsWith("@actor:"), id + " is offered by an actor NPC");
            assertFalse(q.getBoolean("repeatable", true), id + " is one-time");
            assertEquals("FRIEND", q.getString("requires-tier"), id);
            assertTrue(q.getMapList("steps").size() >= 2, id + " is a chain, not a single order");
            assertTrue(q.getInt("rewards.money") > 0, id);
            assertFalse(stories.contains(id), id + " must not shadow a board quest");
        }
    }

    @Test
    void theElixirIsGivenBeforeItsRecipeIsTaught() {
        var quests = bundled("npc_personal.yml").getConfigurationSection("npc_quests");
        for (String kind : new String[] {"revive", "adaptation"}) {
            var sample = quests.getConfigurationSection("personal_innkeeper_" + kind + "_sample");
            var recipe = quests.getConfigurationSection("personal_innkeeper_" + kind);
            assertNotNull(sample, kind);
            assertEquals("personal_innkeeper_" + kind + "_sample", recipe.getString("requires-completed"));
            assertTrue(sample.getStringList("rewards.commands").get(0).contains("givebeverage %player% " + kind + "_elixir"));
            assertFalse(sample.contains("rewards.unlock-recipe"), "the first chain gives the drink only");
            assertEquals(kind + "_elixir", recipe.getString("rewards.unlock-recipe"));
        }
    }

    @Test
    void personalOffersShowAsButtonsAndAreGreyedWhileAnotherQuestRuns() {
        var dialogs = NpcDialogs.load(bundled("npc_dialogs.yml"));
        var hunter = dialogs.entries().stream().filter(e -> e.id().equals("hunter")).findFirst().orElseThrow();
        var free = NpcDialogWindow.options(hunter, dialogs.labels(), java.util.List.of(), false, true, "", false, false,
                java.util.List.of(new PersonalOffer("personal_hunter_wolf", "Тропа серого волка", false)));
        var open = free.stream().filter(o -> o.kind() == Kind.PERSONAL).findFirst().orElseThrow();
        assertEquals("personal_hunter_wolf", open.payload());
        assertTrue(open.label().startsWith("[ЛИЧНОЕ] "));
        var busy = NpcDialogWindow.options(hunter, dialogs.labels(), java.util.List.of(), false, true, "", false, false,
                java.util.List.of(new PersonalOffer("personal_hunter_wolf", "Тропа серого волка", true)));
        var grey = busy.stream().filter(o -> o.kind() == Kind.PERSONAL).findFirst().orElseThrow();
        assertEquals("done", grey.payload());
        assertTrue(grey.label().contains("сначала завершите текущее поручение"));
    }
}
