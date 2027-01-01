package dev.akre.covenant.types;

import dev.akre.covenant.test.TestTypeSystem;
import dev.akre.covenant.test.TestTypeSystemBuilder;
import org.junit.jupiter.api.Test;

import static dev.akre.covenant.test.TypeAssertions.*;

public class ArrayTypesTest {

    public static final TestTypeSystem SYSTEM = TestTypeSystem.of(JsonTypeSystem.INSTANCE);

    @Test
    public void testArrayBasics() {
        SYSTEM.assertThat("Array").satisfies("Array");
        SYSTEM.assertThat("Array<Int, Int>").satisfies("Array");
        SYSTEM.assertThat("Array").notSatisfies("Array<Int>");
    }

    @Test
    public void testArrayCovariance() {
        SYSTEM.assertThat("Array<Int>").satisfies("Array<Float>");
        SYSTEM.assertThat("Array<Float>").notSatisfies("Array<Int>");
        SYSTEM.assertThat("Array<Int>").satisfies("Array<Int | String>");
        SYSTEM.assertThat("Array<Object<Id: String>>")
                .satisfies("Array<Null | Object<Id: String>>");
    }

    @Test
    public void testArrayTermNavigation() {
        SYSTEM.assertThat("Array<Int, String>")
                .term(0, satisfies("Int"))
                .term(1, satisfies("String"))
                .term(2, isBottom());

        SYSTEM.assertThat("Array<Int, String>:0").satisfies("Int");
        SYSTEM.assertThat("Array<Int, String>:2").isBottom();

        // Variadic elements are optional (T?) because they might not exist
        SYSTEM.assertThat("Array<Int...>")
                .term(0, satisfies("Int?"), notSatisfies("Int"));

        // Mixed prefix and variadic
        SYSTEM.assertThat("Array<String, Int...>")
                .term(0, satisfies("String"))
                .term(1, satisfies("Int?"));

        // Algebraic
        SYSTEM.assertThat("Array<Int> | Array<String>").term(0, isEquivalentTo("Int | String"));
        SYSTEM.assertThat("Array<Int> & Array<Float>").term(0, isEquivalentTo("Int"));
    }

    @Test
    public void testScalarTermNavigation() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE)
                .atom("Decimal")
                .atom("CurrencyCode")
                .atom("Scalar")
                .positionalPattern()
                .minParams(2)
                .build();

        system.assertThat("Scalar<Decimal, 'USD'>")
                .term(0, satisfies("Decimal"))
                .term(1, satisfies("'USD'"), notSatisfies("CurrencyCode & 'USD'"));
    }

    @Test
    public void testVariadic() {
        SYSTEM.assertThat("Array<Bool...>").satisfies("Array<Bool?, Bool...>");
        SYSTEM.assertThat("Array<Any...>").satisfies("Array<Any, Any...>");
        SYSTEM.assertThat("Array<Bool...>").satisfies("Array<Any, Any...>");
    }

    @Test
    public void testPositionalAlgebra() {
        // Fixed-length intersection
        SYSTEM.assertThat("Array<Number, String> & Array<Int, Any>")
                .isEquivalentTo("Array<Int, String>");
        SYSTEM.assertThat("Array<Int, String> & Array<String, Int>").isBottom();
        SYSTEM.assertThat("Array<Int> & Array<Int, String>").isBottom();

        // Variadic intersection
        SYSTEM.assertThat("Array<Int, Int> & Array<Number...>").isEquivalentTo("Array<Int, Int>");
        SYSTEM.assertThat("Array<Number, Number> & Array<Int...>").isEquivalentTo("Array<Int, Int>");
        SYSTEM.assertThat("Array<Int, String> & Array<Int...>").isBottom();
        SYSTEM.assertThat("Array<Int, Number...> & Array<Number, Int...>")
                .isEquivalentTo("Array<Int, Int...>");

        // Union
        SYSTEM.assertThat("Array<Int, String> | Array<Int, Bool>")
                .isEquivalentTo("Array<Int, (String | Bool)>");
        SYSTEM.assertThat("Array<Int> | Array<Int, String>")
                .isEquivalentTo("Array<Int> | Array<Int, String>");

        // Tuple-like intersection with shared parents
        SYSTEM.assertThat("Array<Int, Float> & Array<Number, Number>")
                .isEquivalentTo("Array<Int, Float>");
    }

    @Test
    public void testArrayConcatenation() {
        // Fixed + Fixed
        SYSTEM.assertThat("Array<Int>").concat("Array<String>").isEquivalentTo("Array<Int, String>");
        SYSTEM.assertThat("Array<Int, Bool>")
                .concat("Array<String, Float>")
                .isEquivalentTo("Array<Int, Bool, String, Float>");

        // Empty + Fixed
        SYSTEM.assertThat("Array<>").concat("Array<Int>").isEquivalentTo("Array<Int>");
        SYSTEM.assertThat("Array<Int>").concat("Array<>").isEquivalentTo("Array<Int>");

        // Left Variadic + Fixed
        SYSTEM.assertThat("Array<Int...>").concat("Array<String>").isEquivalentTo("Array<(Int | String)...>");
        SYSTEM.assertThat("Array<Int, String...>")
                .concat("Array<Bool>")
                .isEquivalentTo("Array<Int, (String | Bool)...>");

        // Fixed + Right Variadic
        SYSTEM.assertThat("Array<Int>").concat("Array<String...>").isEquivalentTo("Array<Int, String...>");

        // Variadic + Variadic
        SYSTEM.assertThat("Array<Int...>").concat("Array<String...>").isEquivalentTo("Array<(Int | String)...>");

        // Complex Absorption
        SYSTEM.assertThat("Array<Int, String...>")
                .concat("Array<Bool, Float>")
                .isEquivalentTo("Array<Int, (String | Bool | Float)...>");
    }
}
