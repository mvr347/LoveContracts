package me.lovelace.lovecontracts.npc.reward;

import me.lovelace.lovecontracts.model.Reward;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PrizeParserTest {

    private static YamlConfiguration yaml(String text) {
        YamlConfiguration cfg = new YamlConfiguration();
        try {
            cfg.loadFromString(text);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        return cfg;
    }

    /** Stands in for Material.matchMaterial, which needs a live server. */
    private static String material(String name) {
        return name.equals("GOLDEN_APPLE") ? name : null;
    }

    @Test
    void readsEveryPrizeKind() {
        var sec = yaml("""
            rewards:
              money: 5i
              unlock-recipe: revive_elixir
              commands:
                - "/say hello %player%"
                - "give %player% apple"
              gems:
                domain: 2
              items:
                GOLDEN_APPLE: 3
              bestiary: true
            """).getConfigurationSection("rewards");
        List<String> warnings = new ArrayList<>();
        List<Reward> prizes = PrizeParser.parse(sec, warnings::add, PrizeParserTest::material);
        assertEquals(List.of(), warnings);
        assertEquals(5, prizes.size());
        assertEquals(Reward.Kind.RECIPE, prizes.get(0).getKind());
        assertEquals("revive_elixir", prizes.get(0).getPayload());
        assertEquals(List.of("say hello %player%", "give %player% apple"), prizes.get(1).getCommands());
        assertEquals("domain", prizes.get(2).getPayload());
        assertEquals(2, prizes.get(2).getCount());
        assertEquals("GOLDEN_APPLE", prizes.get(3).getPayload());
        assertEquals(Reward.Kind.BESTIARY, prizes.get(4).getKind());
    }

    @Test
    void aPrizeIsNeverMoney() {
        for (Reward prize : PrizeParser.parse(yaml("unlock-recipe: x\nbestiary: true\ngems: {demos: 1}\n"), w -> fail(w))) {
            assertFalse(prize.isMoney());
            assertEquals(0.0, prize.getAmount(), "a prize must not count in any money sum");
            assertTrue(prize.getDisplayLines().isEmpty());
        }
    }

    @Test
    void moneyOnlySectionHasNoPrizes() {
        assertTrue(PrizeParser.parse(yaml("money: 10"), w -> fail(w)).isEmpty());
        assertTrue(PrizeParser.parse(null, w -> fail(w)).isEmpty());
    }

    @Test
    void badEntriesAreReportedAndSkipped() {
        List<String> warnings = new ArrayList<>();
        var prizes = PrizeParser.parse(yaml("""
            unlock-recipe: ""
            commands: []
            gems: {domain: 0}
            items: {NOT_A_MATERIAL: 1, AIR: 1}
            """), warnings::add, PrizeParserTest::material);
        assertTrue(prizes.isEmpty());
        assertEquals(5, warnings.size(), warnings.toString());
    }

    @Test
    void amountsAreCappedToOneStack() {
        var prizes = PrizeParser.parse(yaml("gems: {domain: 500}"), w -> fail(w));
        assertEquals(PrizeParser.MAX_STACK, prizes.get(0).getCount());
    }

    @Test
    void moneyRewardKeepsItsAmountAndCeiling() {
        Reward money = Reward.money(100).capped(40);
        assertTrue(money.isMoney());
        assertEquals(40.0, money.getAmount());
    }
}
