package com.torrenta.secrets;

/** A keychain call that failed: the store's own words (an OS status, a D-Bus error), never the secret. */
public final class SecretStoreException extends Exception {

    public SecretStoreException(String message) {
        super(message);
    }

    public SecretStoreException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public String getMessage() {
        String message = super.getMessage();
        return message == null ? "keychain error" : message;
    }
}
