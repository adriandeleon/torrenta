package com.torrenta;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import com.torrenta.store.Settings;
import com.torrenta.ui.Stores;

/**
 * The config read that overlaps the toolkit's start (PERF-16, Pauta 6.2.0): {@link #start} runs on a
 * daemon {@code config-read} thread from {@code main}, before the launch: the keychain, the settings,
 * then the window's stores. {@code App.init} and {@code start} take the results, waiting only for what
 * is not yet read; nothing on the FX thread reads a config file (PERF-01).
 */
final class ConfigRead {

    private final CompletableFuture<Settings> settings = new CompletableFuture<>();
    private final CompletableFuture<Stores> stores = new CompletableFuture<>();

    private ConfigRead() {}

    /** Starts reading {@code configDir} on a thread of its own and returns at once. */
    static ConfigRead start(Path configDir) {
        ConfigRead read = new ConfigRead();
        Thread.ofPlatform().daemon().name("config-read").start(() -> read.read(configDir));
        return read;
    }

    private void read(Path configDir) {
        try {
            // The keychain before the settings: the proxy's password is read through it.
            Startup.secrets(configDir);
            Settings loaded = new Settings(configDir.resolve(Settings.FILE_NAME));
            loaded.load();
            settings.complete(loaded);
        } catch (RuntimeException | Error e) {
            settings.completeExceptionally(e);
        }
        try {
            stores.complete(Stores.load(configDir));
        } catch (RuntimeException | Error e) {
            stores.completeExceptionally(e);
        }
    }

    /** The settings, waiting for the read if it is still going. */
    Settings settings() {
        return settings.join();
    }

    /** The window's stores, waiting for the read if it is still going. */
    Stores stores() {
        return stores.join();
    }
}
