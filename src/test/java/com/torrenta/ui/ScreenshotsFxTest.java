package com.torrenta.ui;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

import javafx.scene.SnapshotParameters;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.transform.Transform;

import com.torrenta.engine.FakeEngine;
import com.torrenta.engine.Torrent;
import com.torrenta.engine.TorrentState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Retakes the README's screenshot from the real window, at 2×, in Editora Light and Editora Dark
 * (DOCS-18, Pauta 6.2.0): a handful of well-known free torrents on a {@link FakeEngine}, the first
 * selected with the details' Overview beside it. It runs only when asked, with the folder to write to:
 * {@code scripts/screenshots.sh}, or {@code ./mvnw test -Dtest=ScreenshotsFxTest
 * -Dtorrenta.shots=docs/images}.
 */
@FxTest
class ScreenshotsFxTest {

    private static final String SHOTS = "torrenta.shots";
    private static final double WIDTH = 1440;
    private static final double HEIGHT = 760;
    private static final double SCALE = 2;
    private static final long GIB = 1L << 30;
    private static final String DOWNLOADS =
            Path.of(System.getProperty("user.home"), "Downloads").toString();

    @Test
    void retakesTheReadmeScreenshotInLightAndDark(@TempDir Path dir) throws Exception {
        String folder = System.getProperty(SHOTS, "");
        assumeTrue(!folder.isBlank(), "set -D" + SHOTS + "=<folder> to retake the screenshots");
        Path out = Path.of(folder).toAbsolutePath();
        Files.createDirectories(out);
        Torrent ubuntu = sample(
                "3b245504cf5f11bbdbe1201cea6a6bf45aee1bc0",
                "ubuntu-24.04.3-desktop-amd64.iso",
                TorrentState.DOWNLOADING,
                0.62,
                6.0,
                4_800_000,
                310_000,
                38);
        FakeEngine engine = new FakeEngine() {
            @Override
            public String description() {
                return "libtorrent 2.1.0.0 (libtorrent4j 2.1.0-39)";
            }
        }.put(ubuntu)
                .put(sample(
                        "8b1c4ff6a8cd9a2ffcc0e4a72fb6b40a1a1f0c3e",
                        "debian-13.1.0-amd64-netinst.iso",
                        TorrentState.SEEDING,
                        1,
                        0.75,
                        0,
                        120_000,
                        12))
                .put(sample(
                        "5c1f6e6d5b2b5a0e7d0e7a1f3c2b9d8e6f4a2c10",
                        "archlinux-2026.12.01-x86_64.iso",
                        TorrentState.DOWNLOADING,
                        0.27,
                        1.4,
                        2_100_000,
                        95_000,
                        21))
                .put(sample(
                        "08ada5a7a6183aae1e09d831df6748d566095a10",
                        "Sintel (Blender Open Movie, 4K)",
                        TorrentState.SEEDING,
                        1,
                        4.2,
                        0,
                        640_000,
                        9))
                .put(sample(
                        "d0a9f1e2c3b4a5968778695a4b3c2d1e0f9e8d7c",
                        "Fedora-Workstation-Live-43.iso",
                        TorrentState.DOWNLOADING,
                        0.41,
                        2.3,
                        0,
                        0,
                        0))
                .withDetail(ubuntu.id(), FakeEngine.richDetail(ubuntu));
        try (WindowFixture f = WindowFixture.open(dir, engine)) {
            Fx.run(() -> {
                f.stage.setWidth(WIDTH);
                f.stage.setHeight(HEIGHT);
            });
            f.action("select-first");
            f.action("detail:overview");
            Fx.pulse();
            shoot(f, Theme.EDITORA_LIGHT, out.resolve("screenshot-light.png"));
            shoot(f, Theme.EDITORA_DARK, out.resolve("screenshot-dark.png"));
        } finally {
            Fx.run(() -> Theme.DEFAULT.apply());
        }
    }

    /** A torrent as the list shows one: its own size, rates and peers. */
    private static Torrent sample(
            String id, String name, TorrentState state, double progress, double gib, long down, long up, int peers) {
        Torrent t = FakeEngine.torrent(id, name, state, progress);
        long size = (long) (gib * GIB);
        long done = (long) (size * progress);
        return new Torrent(
                t.id(),
                t.name(),
                size,
                done,
                progress,
                state,
                down,
                up,
                peers,
                Math.max(0, peers / 3),
                (long) (done * 0.4),
                done,
                t.added(),
                t.completed(),
                t.tracker(),
                t.savePath(),
                down == 0 && state == TorrentState.DOWNLOADING,
                t.sequential(),
                t.seedingTime(),
                "Linux ISOs",
                List.of(),
                t.error(),
                t.trackers(),
                t.trackerError(),
                t.queued(),
                t.queuePosition(),
                t.moving(),
                t.superSeeding());
    }

    private static void shoot(WindowFixture f, Theme theme, Path file) throws Exception {
        Fx.run(theme::apply);
        Fx.pulse();
        Fx.pulse();
        WritableImage image = Fx.call(() -> {
            SnapshotParameters params = new SnapshotParameters();
            params.setTransform(Transform.scale(SCALE, SCALE));
            return f.stage.getScene().getRoot().snapshot(params, null);
        });
        Files.write(file, png(image));
    }

    /** The image as an RGB PNG, written with the JDK alone (no javafx.swing, no AWT). */
    static byte[] png(WritableImage image) throws IOException {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        int[] argb = new int[width * height];
        image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), argb, 0, width);
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        try (DeflaterOutputStream z = new DeflaterOutputStream(raw)) {
            byte[] row = new byte[1 + width * 3];
            for (int y = 0; y < height; y++) {
                row[0] = 0; // no filter
                for (int x = 0; x < width; x++) {
                    int p = argb[y * width + x];
                    row[1 + x * 3] = (byte) (p >> 16);
                    row[2 + x * 3] = (byte) (p >> 8);
                    row[3 + x * 3] = (byte) p;
                }
                z.write(row);
            }
        }
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(file);
        out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'});
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        DataOutputStream h = new DataOutputStream(header);
        h.writeInt(width);
        h.writeInt(height);
        h.write(new byte[] {8, 2, 0, 0, 0}); // 8-bit RGB, deflate, no filter method, no interlace
        chunk(out, "IHDR", header.toByteArray());
        chunk(out, "IDAT", raw.toByteArray());
        chunk(out, "IEND", new byte[0]);
        return file.toByteArray();
    }

    private static void chunk(DataOutputStream out, String type, byte[] data) throws IOException {
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        out.writeInt(data.length);
        out.write(name);
        out.write(data);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        out.writeInt((int) crc.getValue());
    }
}
