package dev.akre.covenant.types;

import dev.akre.covenant.api.TypeAttribute;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.NonNull;

/**
 * Default immutable {@link TypeEngine} storing resolved {@link TypeDef} definitions and precomputed
 * abstract-to-concrete descendant caches.
 */
public record DefaultTypeEngine(
        Map<String, TypeDef> typeDefs,
        TypeParser parser,
        TypeDef topDef,
        TypeDef bottomDef,
        TypeDef nilDef,
        Map<String, Set<NominalDef>> concreteDescendantsByAbstract)
        implements TypeEngine {

    public DefaultTypeEngine {
        typeDefs = Collections.unmodifiableMap(new LinkedHashMap<>(typeDefs));
        if (topDef == null) {
            topDef = typeDefs.values().stream()
                    .filter(TopType.class::isInstance)
                    .findFirst()
                    .orElseThrow();
        }
        if (bottomDef == null) {
            bottomDef = typeDefs.values().stream()
                    .filter(BottomType.class::isInstance)
                    .findFirst()
                    .orElseThrow();
        }
        if (nilDef == null) {
            nilDef = typeDefs.values().stream()
                    .filter(t -> t.attributes().contains(TypeAttribute.NULL_SEMANTICS))
                    .findFirst()
                    .orElse(null);
        }
        if (concreteDescendantsByAbstract == null) {
            concreteDescendantsByAbstract = TypeEngine.computeConcreteDescendantsMap(typeDefs);
        }
    }

    public DefaultTypeEngine(
            Map<String, TypeDef> typeDefs,
            TypeParser parser,
            TypeDef topDef,
            TypeDef bottomDef,
            TypeDef nilDef) {
        this(typeDefs, parser, topDef, bottomDef, nilDef, null);
    }

    public DefaultTypeEngine(Map<String, TypeDef> typeDefs, TypeParser parser) {
        this(typeDefs, parser, null, null, null, null);
    }

    @Override
    public Set<NominalDef> concreteDescendants(NominalDef nominal) {
        Set<NominalDef> cached = concreteDescendantsByAbstract.get(nominal.name());
        return cached != null ? cached : TypeEngine.super.concreteDescendants(nominal);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DefaultTypeEngine that)) return false;
        return Objects.equals(typeDefs, that.typeDefs);
    }

    @Override
    public int hashCode() {
        return Objects.hash(typeDefs);
    }

    @Override
    public @NonNull String toString() {
        return "DefaultTypeEngine[types=" + typeDefs.keySet() + "]";
    }
}
