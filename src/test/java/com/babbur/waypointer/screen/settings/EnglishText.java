package com.babbur.waypointer.screen.settings;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** The bundled English text, for tests that search or read settings the way an English player sees them. */
final class EnglishText {

    static final SettingsSearch.TranslationResolver RESOLVER = load();

    private EnglishText() {}

    private static SettingsSearch.TranslationResolver load() {
        try (InputStream in = EnglishText.class.getResourceAsStream("/assets/waypointer/lang/en_us.json")) {
            if (in == null) throw new IllegalStateException("en_us.json is not on the test classpath");
            JsonObject english = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            return key -> english.has(key) ? english.get(key).getAsString() : key;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
