package dev.akre.covenant.api;

/**
 * Fluent builder for creating a {@link TypeSystem}.
 */
public interface TypeSystemBuilder {

    /**
     * Copies all atom, template, alias, function, and custom constraint definitions from an
     * existing {@link TypeSystem} into this builder.
     */
    TypeSystemBuilder extend(TypeSystem base);

    /**
     * Registers a new atomic type identity.
     */
    TypeSystemBuilder atom(String name);

    /**
     * Declares the current atom as the universal top type.
     */
    TypeSystemBuilder asTop();

    /**
     * Declares the current atom as the universal bottom type.
     */
    TypeSystemBuilder asBottom();

    /**
     * Opts the current atom into null semantics.
     */
    TypeSystemBuilder asNull();

    /**
     * Opts the current atom into numeric range constraint capabilities.
     */
    TypeSystemBuilder supportsNumericBounds();

    /**
     * Opts the current atom into integral numeric constraint enforcement.
     *
     * @return this builder.
     */
    TypeSystemBuilder asInteger();

    /**
     * Opts the current atom into textual length constraint capabilities.
     */
    TypeSystemBuilder supportsTextualBounds();

    /**
     * Opts the current atom into boolean domain semantics ({@code true} / {@code false}).
     */
    TypeSystemBuilder asBoolean();

    /**
     * Marks the current atom as abstract so its sub-universe is partitioned by its subtypes or
     * {@link #closedDomain(String...)}.
     */
    TypeSystemBuilder asAbstract();

    /**
     * Declares that the current atom satisfies all specified parents.
     */
    TypeSystemBuilder satisfies(String... parents);

    /**
     * Declares that the current atom is satisfied by all specified children.
     */
    TypeSystemBuilder satisfiedBy(String... children);

    /**
     * Restricts the current atom to a closed domain of member type expressions
     * (such as symbol literals, value constraints, or literals).
     *
     * @param expressions member expressions defining the exhaustive domain of this atom.
     * @return this builder.
     */
    TypeSystemBuilder closedDomain(String... expressions);

    /**
     * Configures the current atom with a positional parameter constructor pattern.
     */
    TypeSystemBuilder positionalPattern();

    /**
     * Configures the current atom with an array-like constructor pattern.
     */
    TypeSystemBuilder arrayPattern();

    /**
     * Configures the current atom with an object-like constructor pattern.
     */
    TypeSystemBuilder objectPattern();

    /**
     * Sets the minimum number of parameters for the current constructor.
     */
    TypeSystemBuilder minParams(int min);

    /**
     * Sets the maximum number of parameters for the current constructor.
     */
    TypeSystemBuilder maxParams(int max);

    /**
     * Registers a type alias.
     */
    TypeSystemBuilder typeAlias(String name, String expression);

    /**
     * Registers a custom constraint parser (kept as an opaque Java hook).
     */
    TypeSystemBuilder registerConstraint(Object parser);

    /**
     * Registers an overloaded function alias with one or more signatures.
     */
    TypeSystemBuilder functionAlias(String name, String... signatures);

    /**
     * Builds the final {@link TypeSystem} instance.
     */
    TypeSystem build();
}
