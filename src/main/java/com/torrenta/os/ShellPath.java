package com.torrenta.os;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.torrenta.Os;
import org.jspecify.annotations.Nullable;

/**
 * The {@code PATH} the tools Torrenta starts run with (CLI-10, Pauta 6.2.0): git and gh for sync,
 * curl for links, a media player, notify-send, cp. On macOS and Linux it is the login shell's, which
 * an app started from Finder or a desktop menu does not inherit (no Homebrew, no {@code ~/.local/bin}),
 * before the one inherited; asked once, on first use, never on the FX thread ({@link #warm} starts it
 * early). Windows has no login shell to ask and keeps the inherited one. The template's, with
 * {@link #prepare}: Java finds a command on the JVM's own {@code PATH}, not the child's, so a bare
 * name is resolved here too.
 */
public final class ShellPath {

    private static volatile @Nullable String cached;

    private ShellPath() {}

    /** Reads the login shell's {@code PATH} on a thread of its own, so the first tool started does not wait. */
    public static void warm() {
        if (!Os.isWindows()) Thread.ofVirtual().name("shell-path").start(ShellPath::path);
    }

    /** The {@code PATH} for a process Torrenta starts. */
    public static String path() {
        String path = cached;
        if (path == null) {
            String inherited = System.getenv().getOrDefault("PATH", "");
            path = Os.isWindows()
                    ? inherited
                    : merged(read(System.getenv().getOrDefault("SHELL", "/bin/sh")), inherited);
            cached = path;
        }
        return path;
    }

    /**
     * {@code pb} with the login shell's {@code PATH} in its environment and its command, when a bare
     * name, resolved through it; as it is on Windows. Returns {@code pb}.
     */
    public static ProcessBuilder prepare(ProcessBuilder pb) {
        if (Os.isWindows()) return pb;
        String path = path();
        pb.environment().put("PATH", path);
        // A copy: the builder keeps the caller's list, which may be immutable (List.of).
        List<String> command = new ArrayList<>(pb.command());
        if (!command.isEmpty()) {
            command.set(0, resolve(command.getFirst(), path));
            pb.command(command);
        }
        return pb;
    }

    /**
     * {@code command} found in {@code path}'s folders, as an absolute path; as it is when it names a
     * path already or is found nowhere (the start then says so as it would have). Pure but for the
     * file system.
     */
    static String resolve(String command, String path) {
        if (command.isEmpty() || command.contains("/") || command.contains(File.separator)) return command;
        for (String folder : path.split(File.pathSeparator)) {
            if (folder.isBlank()) continue;
            try {
                Path candidate = Path.of(folder.strip(), command);
                if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) return candidate.toString();
            } catch (InvalidPathException e) {
                // a folder that is no path: skipped
            }
        }
        return command;
    }

    /** {@code login}'s folders, then the inherited ones it lacks, each once, in order. Pure. */
    static String merged(@Nullable String login, String inherited) {
        LinkedHashSet<String> folders = new LinkedHashSet<>();
        List<String> parts = new ArrayList<>();
        if (login != null) parts.addAll(List.of(login.split(File.pathSeparator)));
        parts.addAll(List.of(inherited.split(File.pathSeparator)));
        for (String folder : parts) if (!folder.isBlank()) folders.add(folder.strip());
        return String.join(File.pathSeparator, folders);
    }

    /** What {@code shell -l} sets {@code PATH} to, or null when it cannot say within five seconds. */
    static @Nullable String read(String shell) {
        try {
            Process process = new ProcessBuilder(shell, "-l", "-c", "printf %s \"$PATH\"")
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .redirectInput(ProcessBuilder.Redirect.from(Os.nullDevice()))
                    .start();
            // Read on its own thread, so a shell that keeps its output open cannot outlast the wait.
            CompletableFuture<byte[]> out = CompletableFuture.supplyAsync(
                    () -> {
                        try {
                            return process.getInputStream().readNBytes(64 * 1024);
                        } catch (IOException e) {
                            return new byte[0];
                        }
                    },
                    r -> Thread.ofVirtual().name("shell-path-read").start(r));
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }
            String path = new String(out.get(1, TimeUnit.SECONDS), StandardCharsets.UTF_8).strip();
            return process.exitValue() == 0 && !path.isEmpty() ? path : null;
        } catch (IOException | ExecutionException | TimeoutException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}
