package com.torrenta.ui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Every test class that boots the toolkit is an {@link FxTest}, so it carries the fx tag (QUAL-06). */
class FxTestTagTest {

    /** What only a test on the toolkit does: the helpers that hand the FX thread work, or start it. */
    private static final Pattern BOOTS =
            Pattern.compile("\\bFx\\.(call|run|pulse|waitUntil)\\(|WindowFixture\\.open\\(|Platform\\.startup\\(");

    @Test
    void everyToolkitTestCarriesTheTag() throws IOException {
        List<String> untagged = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/test/java"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String text = Files.readString(f);
                boolean testClass = text.contains("@Test") || text.contains("@ParameterizedTest");
                if (testClass && BOOTS.matcher(text).find() && !text.contains("@FxTest"))
                    untagged.add(f.getFileName().toString());
                if (text.contains("@ExtendWith(" + "FxToolkit.class)") && !f.endsWith("FxTest.java"))
                    untagged.add(f.getFileName().toString() + " (the extension without the tag)");
            }
        }
        assertEquals(List.of(), untagged);
    }

    @Test
    void theAnnotationBootsTheToolkitAndCarriesTheTag() {
        org.junit.jupiter.api.extension.ExtendWith extend =
                FxTest.class.getAnnotation(org.junit.jupiter.api.extension.ExtendWith.class);
        assertEquals(List.of(FxToolkit.class), List.of(extend.value()));
        assertEquals(
                FxTest.TAG,
                FxTest.class.getAnnotation(org.junit.jupiter.api.Tag.class).value());
    }
}
