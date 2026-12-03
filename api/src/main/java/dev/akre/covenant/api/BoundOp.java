package dev.akre.covenant.api;

/**
 * Relational and equality operators supported by built-in value constraints.
 */
public enum BoundOp {
    EQ("eq"),
    NEQ("neq"),
    GT("gt"),
    GTE("gte"),
    LT("lt"),
    LTE("lte");

    private final String symbol;

    BoundOp(String symbol) {
        this.symbol = symbol;
    }

    public String symbol() {
        return symbol;
    }
}
