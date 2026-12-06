package com.torrenta.store;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** PLAT-14 (Pauta 6.2.0): the config folder's JSON, and settings' text through it unchanged. */
class ConfigJsonTest {

    record Holder(int schema, SortedMap<String, Object> settings) {}

    @Test
    void aSettingsTextComesBackExactlyAsItWent() throws IOException {
        Map<String, String> texts = new LinkedHashMap<>();
        List<String> samples = List.of(
                "true",
                "false",
                "True",
                "6881",
                "-1",
                "0",
                "007",
                "-0",
                "1.5",
                "0.10",
                "1e3",
                "1E+3",
                "12345678901234567890",
                "",
                " 5",
                "5 ",
                "nord-dark",
                "a=b",
                "{\"x\":1}",
                "[1,2]",
                "null",
                "-0.5",
                "1.",
                ".5",
                "+5",
                "NaN",
                "Infinity",
                "über",
                "line\nbreak");
        for (int i = 0; i < samples.size(); i++) texts.put("k" + i, samples.get(i));

        String file = ConfigJson.text(new Holder(2, ConfigJson.values(texts)));
        Holder read = ConfigJson.parse(file, Holder.class);

        assertEquals(texts, new LinkedHashMap<>(ConfigJson.texts(read.settings())), file);
    }

    @Test
    void aBooleanOrANumberAsWrittenIsOneInTheFile() throws IOException {
        assertEquals(Boolean.TRUE, ConfigJson.value("true"));
        assertEquals(BigInteger.valueOf(6881), ConfigJson.value("6881"));
        assertEquals(BigInteger.valueOf(-1), ConfigJson.value("-1"));
        assertEquals(new java.math.BigDecimal("1.5"), ConfigJson.value("1.5"));
        for (String text : List.of("007", "-0", "True", "", " 5", "+5", "nord-dark", "1E+3"))
            assertEquals(text, ConfigJson.value(text), "kept as text: " + text);

        String file = ConfigJson.text(new Holder(2, ConfigJson.values(Map.of("port", "6881", "on", "true"))));
        assertTrue(file.contains("\"port\" : 6881"), file);
        assertTrue(file.contains("\"on\" : true"), file);
    }

    @Test
    void aValueAPersonTypedAsJsonReadsAsItsText() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("list", List.of(1, 2));
        values.put("gone", null);
        Map<String, String> texts = ConfigJson.texts(values);
        assertEquals("[1,2]", texts.get("list"));
        assertFalse(texts.containsKey("gone"), "a null is no setting");
    }

    @Test
    void theSameContentIsTheSameBytesAndTheWriteLeavesNothingBeside(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("x.json");
        Holder holder = new Holder(2, ConfigJson.values(Map.of("b", "2", "a", "1")));
        ConfigJson.write(file, holder);
        String first = Files.readString(file);
        ConfigJson.write(file, holder);
        assertEquals(first, Files.readString(file));
        assertTrue(first.indexOf("\"a\"") < first.indexOf("\"b\""), "keys sorted");
        assertEquals(2, ConfigJson.schemaOf(file));
        try (var list = Files.list(dir)) {
            assertEquals(
                    List.of("x.json"), list.map(p -> p.getFileName().toString()).toList());
        }
    }

    @Test
    void aFileWithNoSchemaIsVersionZero(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("old.json"), "{\"settings\": {}}");
        assertEquals(0, ConfigJson.schemaOf(file));
    }

    record Item(
            @org.jspecify.annotations.Nullable String name,
            @org.jspecify.annotations.Nullable Integer count) {}

    /** A list file read entry by entry, as the hand-written readers did: a bad field costs that field. */
    @Test
    void aFieldOfTheWrongKindCostsTheFieldAndAnEntryThatIsNoneIsSkipped() throws IOException {
        List<Item> read = ConfigJson.items(
                "[{\"name\": \"a\", \"count\": \"many\"}, {\"name\": 7, \"count\": 2}, 42, [1],"
                        + " {\"name\": \"c\", \"count\": 3, \"extra\": {\"deep\": [1]}}, null]",
                Item.class,
                "items");
        assertEquals(List.of(new Item("a", null), new Item(null, 2), new Item("c", 3)), read);
        assertEquals(List.of("x"), ConfigJson.items("[\"x\", 7, true, {}]", String.class, "tags"), "text only");
        org.junit.jupiter.api.Assertions.assertThrows(
                IOException.class, () -> ConfigJson.items("{\"not\": \"a list\"}", Item.class, "items"));
    }
}
