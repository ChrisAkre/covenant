package dev.akre.covenant.types;

import java.util.Collection;
import java.util.Objects;
import java.util.Set;

/**
 * Represents a type that must match a specific symbol value (quoted identifier).
 */
public record SymbolType(String value) implements TypeDef {

    @Override
    public boolean satisfiesOther(TypeEngine system, TypeDef other) {
        if (other instanceof LengthConstraint lc) {
            int len = value.length();
            return len >= lc.min() && (lc.max() == null || len <= lc.max());
        }
        return other instanceof SymbolType s && this.value.equals(s.value());
    }

    @Override
    public Collection<TypeDef> prune(TypeEngine system, TypeDef other) {
        if (other instanceof SymbolType s) {
            return this.value.equals(s.value()) ? Set.of(this) : Set.of();
        }
        return null;
    }

    @Override
    public Collection<TypeDef> graft(TypeEngine system, TypeDef other) {
        if (other instanceof SymbolType s) {
            return this.value.equals(s.value()) ? Set.of(this) : null;
        }
        return null;
    }

    @Override
    public Collection<TypeDef> invert(TypeEngine system) {
        return null;
    }

    @Override
    public String repr() {
        return "'" + value.replace("'", "''") + "'";
    }

    @Override
    public String toString() {
        return repr();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SymbolType that)) return false;
        return Objects.equals(value, that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(value);
    }
}
