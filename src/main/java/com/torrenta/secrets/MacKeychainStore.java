package com.torrenta.secrets;

import java.lang.foreign.AddressLayout;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * The macOS login keychain through the Security framework's generic-password calls, by FFM. Each
 * secret is a generic password item with the service and account names. Items Torrenta creates are
 * readable by it without a prompt; macOS may ask once when another build reads them.
 */
final class MacKeychainStore implements SecretStore {

    /** {@code errSecItemNotFound}. */
    static final int ITEM_NOT_FOUND = -25300;

    private static final AddressLayout A = ValueLayout.ADDRESS;
    private static final ValueLayout.OfInt I = ValueLayout.JAVA_INT;

    private record Lib(
            MethodHandle find,
            MethodHandle add,
            MethodHandle modify,
            MethodHandle delete,
            MethodHandle freeContent,
            MethodHandle release) {}

    private final byte[] service;
    private final @Nullable Lib lib;

    MacKeychainStore(String service) {
        this.service = service.getBytes(StandardCharsets.UTF_8);
        this.lib = load();
    }

    private static @Nullable Lib load() {
        try {
            Arena global = Arena.global();
            SymbolLookup security =
                    SymbolLookup.libraryLookup("/System/Library/Frameworks/Security.framework/Security", global);
            SymbolLookup cf = SymbolLookup.libraryLookup(
                    "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", global);
            Linker linker = Linker.nativeLinker();
            return new Lib(
                    linker.downcallHandle(
                            security.findOrThrow("SecKeychainFindGenericPassword"),
                            FunctionDescriptor.of(I, A, I, A, I, A, A, A, A)),
                    linker.downcallHandle(
                            security.findOrThrow("SecKeychainAddGenericPassword"),
                            FunctionDescriptor.of(I, A, I, A, I, A, I, A, A)),
                    linker.downcallHandle(
                            security.findOrThrow("SecKeychainItemModifyAttributesAndData"),
                            FunctionDescriptor.of(I, A, A, I, A)),
                    linker.downcallHandle(security.findOrThrow("SecKeychainItemDelete"), FunctionDescriptor.of(I, A)),
                    linker.downcallHandle(
                            security.findOrThrow("SecKeychainItemFreeContent"), FunctionDescriptor.of(I, A, A)),
                    linker.downcallHandle(cf.findOrThrow("CFRelease"), FunctionDescriptor.ofVoid(A)));
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    @Override
    public String name() {
        return "macOS Keychain";
    }

    @Override
    public boolean available() {
        return lib != null;
    }

    @Override
    public Optional<String> read(String account) throws SecretStoreException {
        Lib lib = loaded();
        byte[] acct = account.getBytes(StandardCharsets.UTF_8);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment length = arena.allocate(I);
            MemorySegment data = arena.allocate(A);
            int status = (int) lib.find()
                    .invokeExact(
                            MemorySegment.NULL,
                            service.length,
                            bytes(arena, service),
                            acct.length,
                            bytes(arena, acct),
                            length,
                            data,
                            MemorySegment.NULL);
            if (status == ITEM_NOT_FOUND) return Optional.empty();
            check(status, "read");
            MemorySegment content = data.get(A, 0);
            try {
                byte[] secret = content.reinterpret(length.get(I, 0)).toArray(ValueLayout.JAVA_BYTE);
                return Optional.of(new String(secret, StandardCharsets.UTF_8));
            } finally {
                int ignored = (int) lib.freeContent().invokeExact(MemorySegment.NULL, content);
            }
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("Keychain read failed: " + e, e);
        }
    }

    @Override
    public void write(String account, String secret) throws SecretStoreException {
        Lib lib = loaded();
        byte[] acct = account.getBytes(StandardCharsets.UTF_8);
        byte[] value = secret.getBytes(StandardCharsets.UTF_8);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment password = bytes(arena, value);
            try {
                MemorySegment item = arena.allocate(A);
                int status = (int) lib.find()
                        .invokeExact(
                                MemorySegment.NULL,
                                service.length,
                                bytes(arena, service),
                                acct.length,
                                bytes(arena, acct),
                                MemorySegment.NULL,
                                MemorySegment.NULL,
                                item);
                if (status == ITEM_NOT_FOUND) {
                    check(
                            (int) lib.add()
                                    .invokeExact(
                                            MemorySegment.NULL,
                                            service.length,
                                            bytes(arena, service),
                                            acct.length,
                                            bytes(arena, acct),
                                            value.length,
                                            password,
                                            MemorySegment.NULL),
                            "add");
                    return;
                }
                check(status, "find");
                MemorySegment ref = item.get(A, 0);
                try {
                    check((int) lib.modify().invokeExact(ref, MemorySegment.NULL, value.length, password), "modify");
                } finally {
                    lib.release().invokeExact(ref);
                }
            } finally {
                password.fill((byte) 0);
                java.util.Arrays.fill(value, (byte) 0);
            }
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("Keychain write failed: " + e, e);
        }
    }

    @Override
    public void delete(String account) throws SecretStoreException {
        Lib lib = loaded();
        byte[] acct = account.getBytes(StandardCharsets.UTF_8);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment item = arena.allocate(A);
            int status = (int) lib.find()
                    .invokeExact(
                            MemorySegment.NULL,
                            service.length,
                            bytes(arena, service),
                            acct.length,
                            bytes(arena, acct),
                            MemorySegment.NULL,
                            MemorySegment.NULL,
                            item);
            if (status == ITEM_NOT_FOUND) return;
            check(status, "find");
            MemorySegment ref = item.get(A, 0);
            try {
                check((int) lib.delete().invokeExact(ref), "delete");
            } finally {
                lib.release().invokeExact(ref);
            }
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("Keychain delete failed: " + e, e);
        }
    }

    /** The bytes as they are, unterminated: the calls take a length; one byte at least, never a null pointer. */
    private static MemorySegment bytes(Arena arena, byte[] bytes) {
        MemorySegment segment = arena.allocate(Math.max(1, bytes.length));
        MemorySegment.copy(bytes, 0, segment, ValueLayout.JAVA_BYTE, 0, bytes.length);
        return segment;
    }

    private Lib loaded() throws SecretStoreException {
        Lib loaded = lib;
        if (loaded == null) throw new SecretStoreException("the Security framework could not be loaded");
        return loaded;
    }

    private static void check(int status, String what) throws SecretStoreException {
        if (status != 0) throw new SecretStoreException("Keychain " + what + " failed (OSStatus " + status + ")");
    }
}
