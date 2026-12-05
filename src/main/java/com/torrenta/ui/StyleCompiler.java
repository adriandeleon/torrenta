package com.torrenta.ui;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javafx.css.Stylesheet;

import org.jspecify.annotations.Nullable;

/**
 * Precompiles the app's stylesheets to JavaFX's binary form (PERF-17, Pauta 6.2.0): every
 * {@code .css} in a folder gets a {@code .bss} beside it, which loads without being parsed. The
 * release build ({@code -Pdist}) runs it over the compiled resources, so the packaged app carries
 * both; {@link UiZoom} and {@link Theme} hand out the {@code .bss} at 100 % and scale the
 * {@code .css} text at any other zoom. No toolkit is needed.
 */
public final class StyleCompiler {

    private StyleCompiler() {}

    /** {@code args[0]}: the folder of stylesheets. */
    public static void main(String[] args) throws IOException {
        List<Path> done = compile(Path.of(args[0]));
        System.out.println("[style-compiler] " + done.size() + " stylesheets precompiled to .bss");
    }

    /** Writes a {@code .bss} beside every {@code .css} in {@code folder}; returns the files written. */
    static List<Path> compile(Path folder) throws IOException {
        List<Path> written = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            for (Path css :
                    files.filter(f -> f.toString().endsWith(".css")).sorted().toList()) {
                Path bss = css.resolveSibling(binaryName(css.getFileName().toString()));
                Stylesheet.convertToBinary(css.toFile(), new File(bss.toString()));
                written.add(bss);
            }
        }
        return written;
    }

    /** {@code app.css} → {@code app.bss}; a name that is no stylesheet as it is. Pure. */
    static String binaryName(String name) {
        return name.endsWith(".css") ? name.substring(0, name.length() - ".css".length()) + ".bss" : name;
    }

    /** A {@code .bss} URL's {@code .css} beside it, the text a zoom scales; any other URL as it is. Pure. */
    static String sourceOf(String url) {
        return url.endsWith(".bss") ? url.substring(0, url.length() - ".bss".length()) + ".css" : url;
    }

    /** The precompiled form of the bundled stylesheet at {@code path} when the build made one. */
    static java.net.@Nullable URL precompiled(Class<?> owner, String path) {
        return path.endsWith(".css") ? owner.getResource(binaryName(path)) : null;
    }
}
