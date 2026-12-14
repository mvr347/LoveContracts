package me.lovelace.lovecontracts.npc.relation;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class GainDefaultsTest {
    @Test
    void codeDefaultsMatchTheShippedConfig() {
        var in = getClass().getClassLoader().getResourceAsStream("config.yml");
        assertNotNull(in);
        var config = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        // A live config.yml lacks keys added by an update, and getInt(path, default) ignores the jar defaults: the code number is what counts there.
        for (var entry : NpcRelations.DEFAULT_GAINS.entrySet())
            assertEquals(entry.getValue(), config.getInt("npc.relations.gains." + entry.getKey(), -1), entry.getKey());
    }
}
