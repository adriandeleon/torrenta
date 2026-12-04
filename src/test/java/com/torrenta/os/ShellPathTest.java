package com.torrenta.os;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** CLI-10 (Pauta 6.2.0): the tools Torrenta starts run on the login shell's PATH. */
class ShellPathTest {

    @Test
    void theLoginShellsFoldersComeFirstEachOnce() {
        String sep = File.pathSeparator;
        assertEquals(
                String.join(sep, "/opt/homebrew/bin", "/usr/bin", "/bin"),
                ShellPath.merged("/opt/homebrew/bin" + sep + "/usr/bin", "/usr/bin" + sep + "/bin"));
        assertEquals("/usr/bin", ShellPath.merged(null, "/usr/bin"), "no answer: the inherited one");
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void aBareNameIsFoundInThePathAndAPathIsLeftAlone(@TempDir Path dir) throws IOException {
        Path tool = Files.writeString(dir.resolve("mytool"), "#!/bin/sh\n");
        Files.setPosixFilePermissions(tool, PosixFilePermissions.fromString("rwxr-xr-x"));
        String path = "/nowhere" + File.pathSeparator + dir;
        assertEquals(tool.toString(), ShellPath.resolve("mytool", path));
        assertEquals("missing-tool", ShellPath.resolve("missing-tool", path), "not found: as it was");
        assertEquals("/bin/sh", ShellPath.resolve("/bin/sh", path), "a path is not looked for");
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void theLoginShellAnswersAndAPreparedProcessCarriesIt() {
        assertNotNull(ShellPath.read("/bin/sh"), "a login shell says its PATH");
        ProcessBuilder pb = ShellPath.prepare(new ProcessBuilder("sh", "-c", "true"));
        assertEquals(ShellPath.path(), pb.environment().get("PATH"));
        assertTrue(pb.command().getFirst().endsWith("/sh"), pb.command().toString());
        ProcessBuilder fromList = ShellPath.prepare(new ProcessBuilder(List.of("sh", "-c", "true")));
        assertTrue(fromList.command().getFirst().endsWith("/sh"), "an immutable list is copied, not set");
    }

    /** Every process Torrenta starts goes through {@link ShellPath#prepare}; the shell read itself apart. */
    @Test
    void everyProcessIsPrepared() throws IOException {
        List<String> bare = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                if (file.endsWith("ShellPath.java")) continue;
                String text = Files.readString(file);
                int at = 0;
                while ((at = text.indexOf("new ProcessBuilder(", at)) >= 0) {
                    if (!text.substring(Math.max(0, at - 40), at).endsWith("ShellPath.prepare("))
                        bare.add(file + " at " + at);
                    at++;
                }
            }
        }
        assertEquals(List.of(), bare);
    }
}
