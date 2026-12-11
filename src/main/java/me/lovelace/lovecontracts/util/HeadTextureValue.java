package me.lovelace.lovecontracts.util;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Pure parsing of a head texture setting (no Bukkit, unit-tested). heads.yml and config accept three spellings:
 * a Base64 "textures" value, a bare texture hash, or a textures.minecraft.net URL, each optionally prefixed with
 * {@code basehead-} (the format ItemsAdder and heads sites hand out).
 */
public final class HeadTextureValue {

    private static final Pattern HASH = Pattern.compile("^[a-fA-F0-9]{32,64}$");
    private static final String BASE = "http://textures.minecraft.net/texture/";

    /** The texture hash that used to be the "next page" arrow; textures.minecraft.net answers 404 for it (verified 2026-12-10). */
    public static final String DEAD_NEXT_HASH = "e1285cd4ed4eab08ec7d27b1a083ab25c930d840b043608ae7931d9766856d7e";
    public static final String NEXT_HASH = "8aa187fede88de002cbd930575eb7ba48d3b1a06d961bdc535800750af764926";

    private HeadTextureValue() {
    }

    /** Returns the Base64 "textures" value for any accepted spelling, or the cleaned input if it is already Base64. */
    public static String toBase64(String input) {
        if (input == null) return "";
        String text = input.trim().replaceAll("\\s+", "");
        if (text.regionMatches(true, 0, "basehead-", 0, 9)) text = text.substring(9).trim();
        if (text.isEmpty()) return "";
        String url = null;
        if (text.startsWith("http://") || text.startsWith("https://")) url = text;
        else if (HASH.matcher(text).matches()) url = BASE + text.toLowerCase(Locale.ROOT);
        if (url == null) return text;
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"" + url + "\"}}}";
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Replaces the dead "next page" texture in the text of an existing server heads.yml, in every spelling
     * (Base64, bare hash, URL). Returns the same instance when nothing had to change.
     */
    public static String migrateDeadNext(String yamlText) {
        if (yamlText == null) return null;
        String out = yamlText.replace(toBase64(DEAD_NEXT_HASH), toBase64(NEXT_HASH));
        return out.replace(DEAD_NEXT_HASH, NEXT_HASH);
    }
}
