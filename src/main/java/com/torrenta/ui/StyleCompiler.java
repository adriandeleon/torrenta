package com.torrenta.ui;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javafx.css.CssParser;
import javafx.css.Declaration;
import javafx.css.Rule;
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

    /**
     * Writes a {@code .bss} beside every {@code .css} in {@code folder}; returns the files written.
     * A sheet whose {@code .bss} does not read back whole is refused, its {@code .bss} deleted: JavaFX
     * 27 writes a duration ({@code 400ms}) it cannot read, and the packaged app then logged "could
     * not deserialize javafx.css.converter.DurationConverter" at every start.
     */
    static List<Path> compile(Path folder) throws IOException {
        List<Path> written = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            for (Path css :
                    files.filter(f -> f.toString().endsWith(".css")).sorted().toList()) {
                Path bss = css.resolveSibling(binaryName(css.getFileName().toString()));
                Stylesheet.convertToBinary(css.toFile(), new File(bss.toString()));
                List<String> lost = lostInBinary(css, bss);
                if (!lost.isEmpty()) {
                    Files.delete(bss);
                    throw new IOException(css.getFileName() + " does not survive as .bss (JavaFX cannot read"
                            + " back the value of " + String.join(", ", lost)
                            + "); set it in code or leave it out of the stylesheets");
                }
                written.add(bss);
            }
        }
        return written;
    }

    /**
     * The declarations ({@code selector property}) whose value has a converter in {@code css} and
     * none once {@code bss} is read back.
     */
    static List<String> lostInBinary(Path css, Path bss) throws IOException {
        Stylesheet text = new CssParser().parse(css.toUri().toURL());
        Stylesheet binary = Stylesheet.loadBinary(bss.toUri().toURL());
        List<String> lost = new ArrayList<>();
        List<Rule> rules = text.getRules();
        for (int r = 0; r < rules.size() && r < binary.getRules().size(); r++) {
            List<Declaration> before = rules.get(r).getDeclarations();
            List<Declaration> after = binary.getRules().get(r).getDeclarations();
            for (int d = 0; d < before.size() && d < after.size(); d++) {
                if (before.get(d).getParsedValue().getConverter() != null
                        && after.get(d).getParsedValue().getConverter() == null) {
                    lost.add(rules.get(r).getSelectors() + " " + before.get(d).getProperty());
                }
            }
        }
        return lost;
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
