package dev.akre.covenant.api;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

/**
 * Opaque handle to a canonical type managed by a {@link TypeSystem}.
 */
@SuppressWarnings("unused")
public interface Type {

    TypeSystem system();

    /**
     * @return a text representation of this type.
     */
    String repr();

    default boolean isNumeric() {
        return is(TypeAttribute.NUMERIC_SEMANTICS);
    }

    default boolean isInteger() {
        return is(TypeAttribute.INTEGER_SEMANTICS);
    }

    default boolean isString() {
        return is(TypeAttribute.STRING_SEMANTICS);
    }

    default boolean isBoolean() {
        return is(TypeAttribute.BOOLEAN_SEMANTICS);
    }

    default boolean isTop() {
        return is(TypeAttribute.TOP_SEMANTICS);
    }

    default boolean isBottom() {
        return is(TypeAttribute.BOTTOM_SEMANTICS);
    }

    default boolean isNull() {
        return is(TypeAttribute.NULL_SEMANTICS);
    }

    default boolean isAbstract() {
        return is(TypeAttribute.ABSTRACT);
    }

    /**
     * @return {@code true} if this type represents a concrete generic object.
     */
    boolean isObject();

    /**
     * @return {@code true} if this type represents a concrete generic array or positional tuple.
     */
    boolean isArray();

    /**
     * @return {@code true} if this type consists exclusively of primitive scalar types.
     */
    boolean isPrimitive();

    /**
     * Legacy assignability check: returns {@code true} if {@code other} is non-bottom and a subtype of {@code this}.
     *
     * @param other another type to check assignability from.
     * @return {@code true} if {@code other} is assignable to this type.
     */
    boolean isAssignableFrom(Type other);

    /**
     * @return {@code true} if this type is non-bottom and assignable to {@code other}.
     */
    default boolean isAssignableTo(Type other) {
        return other.isAssignableFrom(this);
    }

    /**
     * Semantic subtyping relation ({@code this <: supertype}), including {@code bottom <: T} for all {@code T}.
     */
    default boolean isSubtypeOf(Type supertype) {
        return isBottom() || supertype.isAssignableFrom(this);
    }

    /**
     * Semantic supertype relation ({@code subtype <: this}).
     */
    default boolean isSupertypeOf(Type subtype) {
        return subtype.isSubtypeOf(this);
    }

    /**
     * Semantic type equivalence ({@code this <: other && other <: this}).
     */
    default boolean isEquivalentTo(Type other) {
        return (isBottom() && other.isBottom()) || (isAssignableFrom(other) && other.isAssignableFrom(this));
    }

    /**
     * Semantic disjointness ({@code this & other == bottom}).
     */
    default boolean isDisjointFrom(Type other) {
        return intersect(other).isBottom();
    }

    Type termAt(String value);

    /**
     * Extracts the inferred type of a named property on object types (distributing over unions and intersections).
     * Returns {@code bottom} on arrays and scalars.
     */
    Type property(String name);

    /**
     * Determines the presence of {@code name} on this type.
     */
    PropertyPresence propertyPresence(String name);

    /**
     * Extracts the inferred element type at {@code index} on array/tuple types (supporting negative indices).
     * Returns {@code bottom} on objects and scalars.
     */
    Type elementAt(long index);

    /**
     * Extracts the union of possible element types selected by an RFC 9535 array slice {@code start:end:step}.
     */
    Type slice(Long start, Long end, long step);

    /**
     * Extracts the value type of container elements (matching Covenant's wildcard value extraction semantics).
     */
    Type valueType();

    /**
     * Extracts the union of all direct child property/element types (including open spread types).
     */
    Type allChildren();

    /**
     * Decomposes direct child element/property types individually before unioning.
     */
    List<Type> childCandidates();

    /**
     * Collects the union of this type and all transitively reachable descendant types.
     */
    Type descendants();

    /**
     * Recursively closes open object types by dropping spread parameters.
     */
    Type close();

    default Type concat(Type other) {
        return TypeUtilities.concatGenericTypes(this, other);
    }

    Type negate();

    Type union(Type other);

    Type intersect(Type other);

    EnumSet<TypeAttribute> attributes();

    default boolean is(TypeAttribute typeAttribute) {
        return attributes().contains(typeAttribute);
    }

    /**
     * @return top-level disjuncts if this type is a union, {@link List#of()} if bottom, or {@code List.of(this)} otherwise.
     */
    List<Type> unionBranches();

    /**
     * @return equality literal value or symbol text if this type encodes a single exact literal value.
     */
    Optional<String> literalValue();

    /**
     * @return the regex pattern string if this type carries a {@code matches} constraint.
     */
    Optional<String> regexPattern();

    /**
     * @return the nominal atom or template name if this type is a nominal definition.
     */
    Optional<String> nominalName();

    default Optional<GenericType> asGeneric() {
        return Optional.empty();
    }

    default Optional<ObjectView> asObject() {
        return Optional.empty();
    }

    default Optional<ArrayView> asArray() {
        return Optional.empty();
    }

    default Optional<TypeFunction> asFunction() {
        return Optional.empty();
    }

    default Optional<TemplateType> asTemplate() {
        return Optional.empty();
    }

    interface TypeFunction extends Type {
        record Overload(Type returnType, List<Type> parameters) {}

        Type evaluate(Type... args);

        List<Overload> overloads(Type... args);
    }

    interface GenericType extends Type {
        List<TypeParameter> genericParameters();

        TemplateType template();
    }

    interface ObjectView extends GenericType {
        Optional<TypeParameter.Named> findNamed(String name);

        List<TypeParameter.Named> namedProperties();

        List<TypeParameter.Constrained> constrainedProperties();

        Type spreadType();

        default boolean isOpen() {
            return !spreadType().isBottom();
        }
    }

    interface ArrayView extends GenericType {
        List<Type> prefixElements();

        Optional<Type> variadicElement();

        default boolean isFixedLength() {
            return variadicElement().isEmpty();
        }

        Type elementUnion();
    }

    interface TemplateType extends Type {
        GenericType construct(List<TypeParameter> genericParameters);

        default GenericType construct(TypeParameter... genericParameters) {
            return construct(Arrays.asList(genericParameters));
        }
    }
}
