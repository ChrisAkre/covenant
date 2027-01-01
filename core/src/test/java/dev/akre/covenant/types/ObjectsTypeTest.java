package dev.akre.covenant.types;

import dev.akre.covenant.api.Type;
import dev.akre.covenant.test.TestTypeSystem;
import dev.akre.covenant.test.TestTypeSystemBuilder;
import org.junit.jupiter.api.Test;

import static dev.akre.covenant.test.TypeAssertions.*;

public class ObjectsTypeTest {

    public static final TestTypeSystem SYSTEM = TestTypeSystem.of(JsonTypeSystem.INSTANCE);

    @Test
    public void testObjectBasics() {
        SYSTEM.assertThat("Object").satisfies("Object");
        SYSTEM.assertThat("Object<id: String>").satisfies("Object");
        SYSTEM.assertThat("Object").notSatisfies("Object<id: String>");
        SYSTEM.assertThat("Object<'id': String>").isEquivalentTo("Object<id: String>");

        // An object requiring an impossible (bottom) property is itself bottom
        SYSTEM.assertThat("Object<'a': bottom>").isBottom();
    }

    @Test
    public void testObjectStructural() {
        // Extra fields in source are fine (width subtyping)
        SYSTEM.assertThat("Object<id: String, age: Int>").satisfies("Object<id: String, ...>");

        // Covariance of field types (depth subtyping)
        SYSTEM.assertThat("Object<id: Int>").satisfies("Object<id: Float>");

        // Missing required field fails
        SYSTEM.assertThat("Object<name: String>").notSatisfies("Object<id: String>");
    }

    @Test
    public void testOptionalFields() {
        SYSTEM.assertThat("Object<>").satisfies("Object<foo?: String>");
        SYSTEM.assertThat("Object<foo: Null>").notSatisfies("Object<foo?: String>");
        SYSTEM.assertThat("Object<foo: String>").satisfies("Object<foo?: String>");
        SYSTEM.assertThat("Object<foo?: String>").satisfies("Object<foo?: String>");
    }

    @Test
    public void testObjectAlgebra() {
        // Union
        SYSTEM.assertThat("Object<foo: String> | Object<bar: Int>").satisfiedBy("Object<foo: String>");
        SYSTEM.assertThat("Object<foo: String> | Object<bar: Int>").satisfiedBy("Object<bar: Int>");

        // Intersection (Property Combination)
        SYSTEM.assertThat("Object<foo: String, bar: Int, ...>")
                .isEquivalentTo("Object<foo: String, ...> & Object<bar: Int, ...>");

        SYSTEM.assertThat("Object<foo: String>")
                .intersect("Object<foo: String>")
                .isEquivalentTo("Object<foo: String>");

        // Open object intersections merge required properties without collapsing to bottom
        SYSTEM.assertThat("Object<'a': Int, ...>")
                .intersect("Object<'b': String, ...>")
                .isEquivalentTo("Object<'a': Int, 'b': String, ...>");

        SYSTEM.assertThat("Object<foo: Object<a: String, ...>, ...>")
                .intersect("Object<foo: Object<b: String, ...>, ...>")
                .satisfies("Object<foo: Object<a: String, b: String, ...>, ...>");

        // Closed & Open Intersection: Result is bottom because 'b' is missing in the closed object
        SYSTEM.assertThat("Object<a: Int> & Object<b: String, ...>").isBottom();
    }

    @Test
    public void testObjectNegation() {
        SYSTEM.assertThat("Object<foo: String> & ~Object<foo: String>").isBottom();
    }

    @Test
    public void testObjectTermNavigation() {
        SYSTEM.assertThat("Object<id: String, age: Int>")
                .term("id", satisfies("String"))
                .term("age", satisfies("Int"));

        SYSTEM.assertThat("Object<id: String>").term("missing").isBottom();

        // Open object
        SYSTEM.assertThat("Object<id: String, ...>").term("any").satisfies("Any");

        // Escaped segments
        SYSTEM.assertThat("Object<id: String>").term("'id'", satisfies("String"));

        // Deep navigation
        SYSTEM.assertThat("Object<user: Object<name: String>>")
                .term("user", term("name", satisfies("String")));

        // Path expression syntax directly in type parser
        SYSTEM.assertThat("Object<user: Object<name: String>>:user:name").evaluatesTo("String");

        // Algebraic
        SYSTEM.assertThat("Object<a: Int> | Object<a: String>").term("a", isEquivalentTo("Int | String"));
        SYSTEM.assertThat("Object<a: Int> & Object<b: String, ...>").term("a").isBottom();
    }

    @Test
    public void testQuotedIdentifiers() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE)
                .atom("SomeQuotedName")
                .typeAlias("QuotedAlias", "'SomeQuotedName'")
                .build();

        system.assertThat("Object<>").term("'no exists'", isBottom());

        system.assertThat("Object<'1': Int, 'property with spaces': String>")
                .term("'1'", satisfies("Int"))
                .term("'2'", isBottom())
                .term("'no exists'", isBottom());

        system.assertThat("QuotedAlias").isEquivalentTo("'SomeQuotedName'");
    }

    @Test
    public void testObjectConcatenation() {
        Type aObject = SYSTEM.expression("Object<a: Int>");
        Type bObject = SYSTEM.expression("Object<b: String>");
        Type anyObject = SYSTEM.expression("Object<...>");

        SYSTEM.assertThat(aObject).concat(bObject).isEquivalentTo("Object<a: Int, b: String>");
        SYSTEM.assertThat(aObject).concat(anyObject).isEquivalentTo("Object<...>");
    }
}
