package dev.akre.covenant.api;

/**
 * Base unchecked exception for Covenant type system errors.
 * <p>
 * Extends {@link IllegalArgumentException} to preserve compatibility with callers catching
 * invalid argument errors while offering structured API exception subtypes.
 */
public class TypeSystemException extends IllegalArgumentException {

    public TypeSystemException(String message) {
        super(message);
    }

    public TypeSystemException(String message, Throwable cause) {
        super(message, cause);
    }
}
