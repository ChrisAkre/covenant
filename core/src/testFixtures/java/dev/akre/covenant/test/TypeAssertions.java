package dev.akre.covenant.test;

import dev.akre.covenant.test.TestTypeSystem.TypeAssertion;

import java.util.function.Consumer;

/**
 * Static matcher factories for use with {@link TypeAssertion#term(String, Consumer[])}
 * and {@link TypeAssertion#term(int, Consumer[])}.
 *
 * <pre>{@code
 * import static dev.akre.covenant.test.TypeAssertions.*;
 *
 * system.assertThat("Object<'1': Int, 'name': String>")
 *     .term("'1'", satisfies("Int"))
 *     .term("'name'", satisfies("String"));
 * }</pre>
 */
public final class TypeAssertions {

    private TypeAssertions() {}

    public static Consumer<TypeAssertion> satisfies(String expected) {
        return a -> a.satisfies(expected);
    }

    public static Consumer<TypeAssertion> notSatisfies(String expected) {
        return a -> a.notSatisfies(expected);
    }

    public static Consumer<TypeAssertion> satisfiedBy(String expected) {
        return a -> a.satisfiedBy(expected);
    }

    public static Consumer<TypeAssertion> notSatisfiedBy(String expected) {
        return a -> a.notSatisfiedBy(expected);
    }

    public static Consumer<TypeAssertion> equivalentTo(String expected) {
        return a -> a.equivalentTo(expected);
    }

    public static Consumer<TypeAssertion> notEquivalentTo(String expected) {
        return a -> a.notEquivalentTo(expected);
    }

    public static Consumer<TypeAssertion> isSubtypeOf(String expected) {
        return a -> a.isSubtypeOf(expected);
    }

    public static Consumer<TypeAssertion> isSupertypeOf(String expected) {
        return a -> a.isSupertypeOf(expected);
    }

    public static Consumer<TypeAssertion> isBottom() {
        return TypeAssertion::isBottom;
    }

    public static Consumer<TypeAssertion> isNotBottom() {
        return TypeAssertion::isNotBottom;
    }

    public static Consumer<TypeAssertion> evaluatesTo(String expected) {
        return a -> a.evaluatesTo(expected);
    }

    public static Consumer<TypeAssertion> printsLike(String expected) {
        return a -> a.printsLike(expected);
    }

    @SafeVarargs
    public static Consumer<TypeAssertion> term(String segment, Consumer<TypeAssertion>... assertions) {
        return a -> a.term(segment, assertions);
    }

    @SafeVarargs
    public static Consumer<TypeAssertion> term(int index, Consumer<TypeAssertion>... assertions) {
        return a -> a.term(index, assertions);
    }
}
