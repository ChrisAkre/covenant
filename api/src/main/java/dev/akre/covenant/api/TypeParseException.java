package dev.akre.covenant.api;

/**
 * Unchecked exception thrown when parsing a Covenant type expression or signature fails.
 */
public class TypeParseException extends TypeSystemException {

    private final String expression;
    private final int offset;

    public TypeParseException(String message) {
        this(message, null, -1, null);
    }

    public TypeParseException(String message, Throwable cause) {
        this(message, null, -1, cause);
    }

    public TypeParseException(String message, String expression, int offset) {
        this(message, expression, offset, null);
    }

    public TypeParseException(String message, String expression, int offset, Throwable cause) {
        super(message, cause);
        this.expression = expression;
        this.offset = offset;
    }

    /**
     * @return the source expression that failed to parse, or {@code null} if unavailable.
     */
    public String expression() {
        return expression;
    }

    /**
     * @return the zero-based character/token offset where parsing failed, or {@code -1} if unavailable.
     */
    public int offset() {
        return offset;
    }
}
