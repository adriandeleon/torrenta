package com.torrenta.ui;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import org.jspecify.annotations.Nullable;

/**
 * A bundled keymap, a JSON resource in {@code com/torrenta/keymaps} (KBD-09, KBD-10, KBD-21; Pauta
 * 6.2.0): Torrenta's own keys ({@code cua.json}, with {@code cua.mac.json} where Cmd takes Ctrl's
 * place), Emacs's ({@code emacs.json}), and IntelliJ IDEA's, VS Code's and Sublime Text's, each with
 * its {@code .mac.json}: Torrenta's keys with each editor's own for what an editor does too (the
 * palette, settings, going to something, the side bar and the panel). Mirada's format and tokens:
 *
 * <pre>{@code
 * { "name": "CUA", "bindings": { "palette.show": "C-S-p", "view.next": "C-tab", ... } }
 * }</pre>
 *
 * <p>A token is {@code C-} Control, {@code M-} Alt (Option on a Mac, Emacs's Meta), {@code Cmd-}
 * Command and {@code S-} Shift before a key's name ({@link #token}). Each binding is read into the
 * form the settings store ({@link Keybindings#portable}), so the platform's command key is {@code
 * Shortcut} and a keymap's chord compares with a recorded one. A command a keymap does not name has
 * no chord there; the user's own keys are laid over it ({@link Keybindings#resolve}, KBD-11).
 *
 * <p>Read the first time it is asked for, each file once. Pure but for the read.
 */
record Keymap(String id, String name, Map<String, KeyCombination> bindings) {

    /** The bundled keymaps, in the order Settings lists them. */
    static final List<String> PRESETS = List.of("cua", "emacs", "intellij", "vscode", "sublime");

    /**
     * Each preset's name as Settings lists it, the {@code name} its file gives: known without reading
     * the file. {@code KeymapTest} holds the two the same. Product names, not translated.
     */
    static final Map<String, String> NAMES = Map.of(
            "cua",
            "CUA",
            "emacs",
            "Emacs",
            "intellij",
            "IntelliJ IDEA",
            "vscode",
            "VS Code",
            "sublime",
            "Sublime Text");

    /** The keymap for a setting that names none of {@link #PRESETS}: Torrenta's own keys. */
    static final String DEFAULT = "cua";

    private static final Map<String, Keymap> LOADED = new ConcurrentHashMap<>();
    private static final JsonFactory JSON = new JsonFactory();

    /** The bundled keymap the setting names, or the default for a name that is not one. */
    static String resolve(@Nullable String id) {
        return id != null && PRESETS.contains(id) ? id : DEFAULT;
    }

    /** {@link #NAMES}' name for {@code id} ({@link #resolve}d). */
    static String name(@Nullable String id) {
        String chosen = resolve(id);
        return NAMES.getOrDefault(chosen, chosen);
    }

    /** The chord this keymap gives {@code id}, or null for none. */
    @Nullable
    KeyCombination chord(String id) {
        return bindings.get(id);
    }

    /** The bundled keymap {@code id} ({@link #resolve}d), its {@code .mac.json} variant on a Mac when it has one. */
    static Keymap load(@Nullable String id, boolean mac) {
        String chosen = resolve(id);
        return LOADED.computeIfAbsent(chosen + (mac ? ".mac" : ""), key -> read(chosen, mac));
    }

    /** The resource a keymap is read from: its {@code .mac.json} on a Mac when there is one. */
    static String resource(String id, boolean mac) {
        String base = "/com/torrenta/keymaps/" + id;
        return mac && Keymap.class.getResource(base + ".mac.json") != null ? base + ".mac.json" : base + ".json";
    }

    private static Keymap read(String id, boolean mac) {
        String resource = resource(id, mac);
        try (InputStream in = Keymap.class.getResourceAsStream(resource)) {
            if (in == null) throw new IOException("no keymap resource " + resource);
            return parse(id, new String(in.readAllBytes(), StandardCharsets.UTF_8), mac);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the keymap " + resource, e);
        }
    }

    /**
     * A keymap from its JSON, each chord as the settings store it for a Mac or not. Throws on
     * anything but a name and an object of tokens, and on a token that names no key: a bundled
     * file is the build's, and a mistake in it should fail a test, not lose a chord. Pure.
     */
    static Keymap parse(String id, String json, boolean mac) throws IOException {
        String name = id;
        Map<String, KeyCombination> bindings = new LinkedHashMap<>();
        try (JsonParser p = JSON.createParser(json)) {
            if (p.nextToken() != JsonToken.START_OBJECT) throw new IOException(id + ": not an object");
            while (p.nextToken() == JsonToken.FIELD_NAME) {
                String field = p.currentName();
                JsonToken value = p.nextToken();
                if ("name".equals(field) && value == JsonToken.VALUE_STRING) {
                    name = p.getText();
                } else if ("bindings".equals(field) && value == JsonToken.START_OBJECT) {
                    while (p.nextToken() == JsonToken.FIELD_NAME) {
                        String command = p.currentName();
                        if (p.nextToken() != JsonToken.VALUE_STRING)
                            throw new IOException(id + ": " + command + " is not one key");
                        KeyCombination chord = token(p.getText());
                        if (chord == null) throw new IOException(id + ": " + command + ": no key " + p.getText());
                        if (bindings.put(command, Keybindings.portable(chord, mac)) != null)
                            throw new IOException(id + ": " + command + " twice");
                    }
                } else {
                    throw new IOException(id + ": unexpected " + field);
                }
            }
        }
        return new Keymap(id, name, Collections.unmodifiableMap(bindings));
    }

    /** Key names as tokens write them, Mirada's: letters and keys by their name, punctuation as itself. */
    private static final Map<String, KeyCode> BY_NAME = byName();

    private static Map<String, KeyCode> byName() {
        Map<String, KeyCode> map = new HashMap<>();
        for (KeyCode code : KeyCode.values()) {
            if (code == KeyCode.UNDEFINED || code.isModifierKey()) continue;
            map.putIfAbsent(code.getName().toLowerCase(Locale.ROOT).replace(' ', '-'), code);
        }
        for (char d = '0'; d <= '9'; d++) map.put(String.valueOf(d), KeyCode.valueOf("DIGIT" + d));
        map.put(",", KeyCode.COMMA);
        map.put(".", KeyCode.PERIOD);
        map.put("/", KeyCode.SLASH);
        map.put("-", KeyCode.MINUS);
        map.put("=", KeyCode.EQUALS);
        map.put(";", KeyCode.SEMICOLON);
        map.put("[", KeyCode.OPEN_BRACKET);
        map.put("]", KeyCode.CLOSE_BRACKET);
        map.put("`", KeyCode.BACK_QUOTE);
        map.put("pageup", KeyCode.PAGE_UP);
        map.put("pagedown", KeyCode.PAGE_DOWN);
        map.put("backspace", KeyCode.BACK_SPACE);
        return Collections.unmodifiableMap(map);
    }

    /**
     * The chord a token names ({@code C-S-p}, {@code M-x}, {@code Cmd-,}), or null for one that names
     * no key. Modifiers in any order; the longest prefix first, so {@code Cmd-} is never {@code C-}.
     */
    static @Nullable KeyCombination token(@Nullable String token) {
        if (token == null || token.isEmpty()) return null;
        List<KeyCombination.Modifier> modifiers = new ArrayList<>();
        String rest = token;
        while (true) {
            if (rest.startsWith("Cmd-") && rest.length() > 4) {
                modifiers.add(KeyCombination.META_DOWN);
                rest = rest.substring(4);
            } else if (rest.startsWith("C-") && rest.length() > 2) {
                modifiers.add(KeyCombination.CONTROL_DOWN);
                rest = rest.substring(2);
            } else if (rest.startsWith("M-") && rest.length() > 2) {
                modifiers.add(KeyCombination.ALT_DOWN);
                rest = rest.substring(2);
            } else if (rest.startsWith("S-") && rest.length() > 2) {
                modifiers.add(KeyCombination.SHIFT_DOWN);
                rest = rest.substring(2);
            } else {
                break;
            }
        }
        KeyCode code = BY_NAME.get(rest);
        return code == null ? null : new KeyCodeCombination(code, modifiers.toArray(KeyCombination.Modifier[]::new));
    }
}
