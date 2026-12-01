package com.torrenta.secrets;

import java.lang.foreign.AddressLayout;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * The freedesktop Secret Service (GNOME Keyring, KWallet) through libsecret's synchronous
 * "password" calls, by FFM. Each secret is an item of the default collection with the attributes
 * {@code service} and {@code account} under the schema {@code com.torrenta.Secret}; libsecret asks
 * the desktop to unlock the collection when it must. Without libsecret, or with no Secret Service on
 * the session bus (a server, an SSH session), {@link #available} is false.
 */
final class LibSecretStore implements SecretStore {

    private static final AddressLayout A = ValueLayout.ADDRESS;
    private static final ValueLayout.OfInt I = ValueLayout.JAVA_INT;

    /**
     * {@code SecretSchema}: name, flags, 32 {@code {name, type}} attribute slots (16 bytes each, a
     * null name ends them), an int and seven pointers reserved: 592 bytes on a 64-bit system.
     */
    private static final long SCHEMA_SIZE = 592;

    private static final long ATTRIBUTES = 16;

    /** The calls, and the schema they all take, in memory that lives as long as the process. */
    private record Lib(
            MethodHandle lookup,
            MethodHandle store,
            MethodHandle clear,
            MethodHandle free,
            MethodHandle errorFree,
            MemorySegment schema) {}

    private final String service;
    private final @Nullable Lib lib;
    private @Nullable Boolean reachable;

    LibSecretStore(String service) {
        this.service = service;
        this.lib = load();
    }

    private static @Nullable Lib load() {
        try {
            Arena global = Arena.global();
            SymbolLookup secret = SymbolLookup.libraryLookup("libsecret-1.so.0", global);
            SymbolLookup glib = SymbolLookup.libraryLookup("libglib-2.0.so.0", global);
            Linker linker = Linker.nativeLinker();
            MethodHandle lookup = linker.downcallHandle(
                    secret.findOrThrow("secret_password_lookup_sync"),
                    FunctionDescriptor.of(A, A, A, A, A, A, A, A, A),
                    Linker.Option.firstVariadicArg(3));
            MethodHandle store = linker.downcallHandle(
                    secret.findOrThrow("secret_password_store_sync"),
                    FunctionDescriptor.of(I, A, A, A, A, A, A, A, A, A, A, A),
                    Linker.Option.firstVariadicArg(6));
            MethodHandle clear = linker.downcallHandle(
                    secret.findOrThrow("secret_password_clear_sync"),
                    FunctionDescriptor.of(I, A, A, A, A, A, A, A, A),
                    Linker.Option.firstVariadicArg(3));
            MethodHandle free =
                    linker.downcallHandle(secret.findOrThrow("secret_password_free"), FunctionDescriptor.ofVoid(A));
            MethodHandle errorFree =
                    linker.downcallHandle(glib.findOrThrow("g_error_free"), FunctionDescriptor.ofVoid(A));
            MemorySegment schema = global.allocate(SCHEMA_SIZE, 8);
            schema.set(A, 0, global.allocateFrom("com.torrenta.Secret"));
            schema.set(I, 8, 0); // SECRET_SCHEMA_NONE
            schema.set(A, ATTRIBUTES, global.allocateFrom("service"));
            schema.set(I, ATTRIBUTES + 8, 0); // SECRET_SCHEMA_ATTRIBUTE_STRING
            schema.set(A, ATTRIBUTES + 16, global.allocateFrom("account"));
            schema.set(I, ATTRIBUTES + 24, 0);
            return new Lib(lookup, store, clear, free, errorFree, schema);
        } catch (RuntimeException | LinkageError e) {
            return null; // no libsecret, or no native access
        }
    }

    @Override
    public String name() {
        return "Secret Service";
    }

    /**
     * Loaded, and the Secret Service answers: a lookup nobody files comes back empty without an
     * error. Asked once; the answer is kept.
     */
    @Override
    public synchronized boolean available() {
        if (lib == null) return false;
        Boolean known = reachable;
        if (known != null) return known;
        boolean answers;
        try {
            read("torrenta-availability-check");
            answers = true;
        } catch (SecretStoreException | RuntimeException e) {
            answers = false;
        }
        reachable = answers;
        return answers;
    }

    @Override
    public Optional<String> read(String account) throws SecretStoreException {
        Lib lib = loaded();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(A);
            MemorySegment found = (MemorySegment) lib.lookup()
                    .invokeExact(
                            lib.schema(),
                            MemorySegment.NULL,
                            error,
                            arena.allocateFrom("service"),
                            arena.allocateFrom(service),
                            arena.allocateFrom("account"),
                            arena.allocateFrom(account),
                            MemorySegment.NULL);
            check(lib, error);
            if (found.equals(MemorySegment.NULL)) return Optional.empty();
            try {
                return Optional.of(found.reinterpret(Long.MAX_VALUE).getString(0));
            } finally {
                lib.free().invokeExact(found);
            }
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("libsecret lookup failed: " + e, e);
        }
    }

    @Override
    public void write(String account, String secret) throws SecretStoreException {
        Lib lib = loaded();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(A);
            MemorySegment password = arena.allocateFrom(secret);
            try {
                int ok = (int) lib.store()
                        .invokeExact(
                                lib.schema(),
                                MemorySegment.NULL, // the default collection
                                arena.allocateFrom(service + ": " + account),
                                password,
                                MemorySegment.NULL,
                                error,
                                arena.allocateFrom("service"),
                                arena.allocateFrom(service),
                                arena.allocateFrom("account"),
                                arena.allocateFrom(account),
                                MemorySegment.NULL);
                check(lib, error);
                if (ok == 0) throw new SecretStoreException("the Secret Service did not store the secret");
            } finally {
                password.fill((byte) 0);
            }
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("libsecret store failed: " + e, e);
        }
    }

    @Override
    public void delete(String account) throws SecretStoreException {
        Lib lib = loaded();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(A);
            int ignored = (int) lib.clear()
                    .invokeExact(
                            lib.schema(),
                            MemorySegment.NULL,
                            error,
                            arena.allocateFrom("service"),
                            arena.allocateFrom(service),
                            arena.allocateFrom("account"),
                            arena.allocateFrom(account),
                            MemorySegment.NULL);
            check(lib, error);
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("libsecret clear failed: " + e, e);
        }
    }

    private Lib loaded() throws SecretStoreException {
        Lib loaded = lib;
        if (loaded == null) throw new SecretStoreException("libsecret is not installed");
        return loaded;
    }

    /** A {@code GError} handed back becomes an exception with its message, and is freed. */
    private static void check(Lib lib, MemorySegment errorOut) throws Throwable {
        MemorySegment error = errorOut.get(A, 0);
        if (error.equals(MemorySegment.NULL)) return;
        // struct GError { GQuark domain; gint code; gchar *message; }
        MemorySegment message = error.reinterpret(16).get(A, 8);
        String text = message.equals(MemorySegment.NULL)
                ? "Secret Service error"
                : message.reinterpret(Long.MAX_VALUE).getString(0);
        lib.errorFree().invokeExact(error);
        throw new SecretStoreException(text);
    }
}
