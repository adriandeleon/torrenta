package com.torrenta.secrets;

import java.lang.foreign.AddressLayout;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.VarHandle;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * The Windows Credential Manager through {@code CredReadW}/{@code CredWriteW}/{@code CredDeleteW},
 * by FFM. Each secret is a generic credential named {@code <service>/<account>}, kept for this
 * machine (not roamed).
 */
final class WindowsCredentialStore implements SecretStore {

    static final int CRED_TYPE_GENERIC = 1;
    static final int CRED_PERSIST_LOCAL_MACHINE = 2;
    static final int ERROR_NOT_FOUND = 1168;

    private static final AddressLayout A = ValueLayout.ADDRESS;
    private static final ValueLayout.OfInt I = ValueLayout.JAVA_INT;

    /**
     * {@code CREDENTIALW} on 64-bit Windows: Flags 0, Type 4, TargetName 8, Comment 16, LastWritten
     * 24, CredentialBlobSize 32, CredentialBlob 40, Persist 48, AttributeCount 52, Attributes 56,
     * TargetAlias 64, UserName 72; 80 bytes.
     */
    private static final long CREDENTIAL_SIZE = 80;

    /**
     * The calls, and where {@code GetLastError} is captured: the capture layout names it only on
     * Windows, so it is read here, never in a static field another platform would load.
     */
    private record Lib(
            MethodHandle read,
            MethodHandle write,
            MethodHandle delete,
            MethodHandle free,
            StructLayout capture,
            VarHandle lastError) {}

    private final String service;
    private final @Nullable Lib lib;

    WindowsCredentialStore(String service) {
        this.service = service;
        this.lib = load();
    }

    private static @Nullable Lib load() {
        try {
            SymbolLookup advapi = SymbolLookup.libraryLookup("Advapi32", Arena.global());
            Linker linker = Linker.nativeLinker();
            Linker.Option lastError = Linker.Option.captureCallState("GetLastError");
            StructLayout capture = Linker.Option.captureStateLayout();
            return new Lib(
                    linker.downcallHandle(
                            advapi.findOrThrow("CredReadW"), FunctionDescriptor.of(I, A, I, I, A), lastError),
                    linker.downcallHandle(advapi.findOrThrow("CredWriteW"), FunctionDescriptor.of(I, A, I), lastError),
                    linker.downcallHandle(
                            advapi.findOrThrow("CredDeleteW"), FunctionDescriptor.of(I, A, I, I), lastError),
                    linker.downcallHandle(advapi.findOrThrow("CredFree"), FunctionDescriptor.ofVoid(A)),
                    capture,
                    capture.varHandle(MemoryLayout.PathElement.groupElement("GetLastError")));
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    @Override
    public String name() {
        return "Windows Credential Manager";
    }

    @Override
    public boolean available() {
        return lib != null;
    }

    private MemorySegment target(Arena arena, String account) {
        return arena.allocateFrom(service + "/" + account, StandardCharsets.UTF_16LE);
    }

    @Override
    public Optional<String> read(String account) throws SecretStoreException {
        Lib lib = loaded();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment state = arena.allocate(lib.capture());
            MemorySegment out = arena.allocate(A);
            int ok = (int) lib.read().invokeExact(state, target(arena, account), CRED_TYPE_GENERIC, 0, out);
            if (ok == 0) {
                int error = (int) lib.lastError().get(state, 0L);
                if (error == ERROR_NOT_FOUND) return Optional.empty();
                throw new SecretStoreException("CredRead failed (error " + error + ")");
            }
            MemorySegment credential = out.get(A, 0).reinterpret(CREDENTIAL_SIZE);
            try {
                int size = credential.get(I, 32);
                byte[] blob = size == 0
                        ? new byte[0]
                        : credential.get(A, 40).reinterpret(size).toArray(ValueLayout.JAVA_BYTE);
                return Optional.of(new String(blob, StandardCharsets.UTF_8));
            } finally {
                lib.free().invokeExact(credential);
            }
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("CredRead failed: " + e, e);
        }
    }

    @Override
    public void write(String account, String secret) throws SecretStoreException {
        Lib lib = loaded();
        byte[] value = secret.getBytes(StandardCharsets.UTF_8);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment blob = arena.allocate(Math.max(1, value.length));
            MemorySegment.copy(value, 0, blob, ValueLayout.JAVA_BYTE, 0, value.length);
            try {
                MemorySegment credential = arena.allocate(CREDENTIAL_SIZE, 8);
                credential.set(I, 4, CRED_TYPE_GENERIC);
                credential.set(A, 8, target(arena, account));
                credential.set(I, 32, value.length);
                credential.set(A, 40, blob);
                credential.set(I, 48, CRED_PERSIST_LOCAL_MACHINE);
                credential.set(A, 72, arena.allocateFrom(account, StandardCharsets.UTF_16LE));
                MemorySegment state = arena.allocate(lib.capture());
                int ok = (int) lib.write().invokeExact(state, credential, 0);
                if (ok == 0)
                    throw new SecretStoreException(
                            "CredWrite failed (error " + lib.lastError().get(state, 0L) + ")");
            } finally {
                blob.fill((byte) 0);
                java.util.Arrays.fill(value, (byte) 0);
            }
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("CredWrite failed: " + e, e);
        }
    }

    @Override
    public void delete(String account) throws SecretStoreException {
        Lib lib = loaded();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment state = arena.allocate(lib.capture());
            int ok = (int) lib.delete().invokeExact(state, target(arena, account), CRED_TYPE_GENERIC, 0);
            if (ok == 0) {
                int error = (int) lib.lastError().get(state, 0L);
                if (error != ERROR_NOT_FOUND) throw new SecretStoreException("CredDelete failed (error " + error + ")");
            }
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("CredDelete failed: " + e, e);
        }
    }

    private Lib loaded() throws SecretStoreException {
        Lib loaded = lib;
        if (loaded == null) throw new SecretStoreException("advapi32 could not be loaded");
        return loaded;
    }
}
