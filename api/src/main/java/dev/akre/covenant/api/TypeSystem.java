package dev.akre.covenant.api;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

/**
 * The core engine that manages atoms, hierarchies, programmatic type construction, and type analysis.
 */
public interface TypeSystem extends AutoCloseable {

    Type type(String name) throws NoSuchElementException;

    Optional<Type> find(String name);

    Type expression(String expression);

    Type.TypeFunction typeFunction(String name) throws NoSuchElementException;

    boolean isAssignableTo(Type self, Type other);

    Type adopt(Type type);

    Type top();

    Type nil();

    Type bottom();

    Type.TemplateType template(String object);

    Set<Type> commonSubtypes(Type self, Type other);

    Map<String, Type> types();

    // --- Programmatic Literals & Symbols ---

    Type literal(String value);

    Type literal(long value);

    Type literal(double value);

    Type literal(BigDecimal value);

    Type literal(boolean value);

    Type symbol(String symbol);

    // --- Built-in Constraint Factories ---

    Type numericBound(BoundOp op, BigDecimal value);

    default Type numericBound(BoundOp op, long value) {
        return numericBound(op, BigDecimal.valueOf(value));
    }

    default Type numericBound(BoundOp op, double value) {
        return numericBound(op, BigDecimal.valueOf(value));
    }

    Type stringBound(BoundOp op, String value);

    Type booleanBound(BoundOp op, boolean value);

    Type matching(String regex);

    Type notMatching(String regex);

    Type lengthBetween(Integer min, Integer max);

    default Type minLength(int min) {
        return lengthBetween(min, null);
    }

    default Type maxLength(int max) {
        return lengthBetween(0, max);
    }

    default Type exactLength(int length) {
        return lengthBetween(length, length);
    }

    // --- Structural Constructors & Bulk Combinators ---

    default Type.GenericType object(List<TypeParameter> properties) {
        return template("Object").construct(properties);
    }

    default Type.GenericType object(TypeParameter... properties) {
        return object(Arrays.asList(properties));
    }

    default Type.GenericType array(Type elementType) {
        return template("Array").construct(List.of(new TypeParameter.Positional(elementType, 0, true)));
    }

    default Type.GenericType tuple(List<Type> elements) {
        List<TypeParameter> params = new java.util.ArrayList<>(elements.size());
        for (int i = 0; i < elements.size(); i++) {
            params.add(new TypeParameter.Positional(elements.get(i), i, false));
        }
        return template("Array").construct(params);
    }

    default Type.GenericType tuple(Type... elements) {
        return tuple(Arrays.asList(elements));
    }

    Type union(Type... types);

    default Type unionAll(Collection<? extends Type> types) {
        return union(types.toArray(Type[]::new));
    }

    Type intersect(Type... types);

    default Type intersectAll(Collection<? extends Type> types) {
        return intersect(types.toArray(Type[]::new));
    }

    default Type evaluate(String functionName, Type... args) {
        return typeFunction(functionName).evaluate(args);
    }

    /**
     * Opens a scoped evaluation session backed by this type system.
     */
    TypeSession newSession();

    @Override
    default void close() {}
}
