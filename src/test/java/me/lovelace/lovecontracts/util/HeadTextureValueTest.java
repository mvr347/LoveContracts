package me.lovelace.lovecontracts.util;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class HeadTextureValueTest {

    private static final String HASH = HeadTextureValue.NEXT_HASH;

    private static String decode(String b64) {
        return new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8);
    }

    @Test
    void bareHashBaseheadAndUrlProduceTheSameTexture() {
        String bare = HeadTextureValue.toBase64(HASH);
        assertTrue(decode(bare).contains("texture/" + HASH));
        assertEquals(bare, HeadTextureValue.toBase64("basehead-" + HASH));
        assertEquals(bare, HeadTextureValue.toBase64("http://textures.minecraft.net/texture/" + HASH));
    }

    @Test
    void base64PassesThroughAndBaseheadPrefixIsStripped() {
        String b64 = HeadTextureValue.toBase64(HASH);
        assertEquals(b64, HeadTextureValue.toBase64("  " + b64 + "\n"));
        assertEquals(b64, HeadTextureValue.toBase64("basehead-" + b64));
        assertEquals("", HeadTextureValue.toBase64(null));
        assertEquals("", HeadTextureValue.toBase64("  "));
    }

    @Test
    void literalFromShippedHeadsYmlIsRecognised() {
        String shipped = "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvZTEyODVjZDRlZDRlYWIwOGVjN2QyN2IxYTA4M2FiMjVjOTMwZDg0MGIwNDM2MDhhZTc5MzFkOTc2Njg1NmQ3ZSJ9fX0=";
        assertEquals(HeadTextureValue.toBase64(HeadTextureValue.NEXT_HASH), HeadTextureValue.migrateDeadNext(shipped));
    }

    @Test
    void deadNextTextureIsReplacedInEverySpelling() {
        String dead = HeadTextureValue.toBase64(HeadTextureValue.DEAD_NEXT_HASH);
        String good = HeadTextureValue.toBase64(HASH);
        String yaml = "  next: \"" + dead + "\"\n  other: " + HeadTextureValue.DEAD_NEXT_HASH + "\n  keep: abc\n";
        String fixed = HeadTextureValue.migrateDeadNext(yaml);
        assertTrue(fixed.contains(good));
        assertFalse(fixed.contains(dead));
        assertFalse(fixed.contains(HeadTextureValue.DEAD_NEXT_HASH));
        assertTrue(fixed.contains("keep: abc"));
        String clean = "  next: \"" + good + "\"\n";
        assertSame(clean, HeadTextureValue.migrateDeadNext(clean));
    }
}
