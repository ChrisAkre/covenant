package dev.akre.covenant.api;

/**
 * Unchecked exception thrown when a type system contract, atom definition,
 * or template instantiation violates structural validation rules.
 */
public class TypeValidationException extends TypeSystemException {

    public TypeValidationException(String message) {
        super(message);
    }

    public TypeValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
