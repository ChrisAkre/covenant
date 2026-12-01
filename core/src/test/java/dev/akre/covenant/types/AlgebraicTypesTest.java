package dev.akre.covenant.types;

import dev.akre.covenant.api.Type;
import org.junit.jupiter.api.Test;

public class AlgebraicTypesTest {

    @Test
    public void testUnion() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        system.assertThat("String").satisfies("String | Int");
        system.assertThat("Int").satisfies("String | Int");
        system.assertThat("String | Int").satisfiedBy("String");
        system.assertThat("Bool").notSatisfies("String | Int");
    }

    @Test
    public void testIntersection() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        system.assertThat("String & 'foo'").satisfies("String");
        system.assertThat("String & 'foo'").satisfies("'foo'");
        system.assertThat("String").notSatisfies("String & 'foo'");

        system.assertThat("Null & ~Null").isBottom();
        system.assertThat("String & ~Null")
                .printsLike("String")
                .isEquivalentTo("String");
    }

    @Test
    public void testRedundantNegationSimplification() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        // Disjoint atoms: A & ~B simplifies to A (both operand orders)
        system.assertThat("String & ~Null").printsLike("String");
        system.assertThat("~Null & String").printsLike("String");
        system.assertThat("(String | Null) & ~Null").printsLike("String");
        system.assertThat("Int & ~String").printsLike("Int");

        // Disjoint structural and symbol types
        system.assertThat("Object<a: Int> & ~Null").printsLike("Object<a: Int>");
        system.assertThat("'foo' & ~'bar'").printsLike("'foo'");

        // Non-disjoint types must preserve negation
        system.assertThat("Number & ~Int").printsLike("Number & ~Int");
        system.assertThat("String & ~'foo'").printsLike("String & ~'foo'");

        // Union dual: if A & B = bottom, then A <: ~B, so A | ~B simplifies to ~B
        system.assertThat("String | ~Null").printsLike("~Null");
        system.assertThat("(String & 'foo') | ~Null").printsLike("~Null");
        system.assertThat("Int | ~Number").printsLike("Int | ~Number");

        // Multiple inheritance: overlapping ancestors must preserve negation; disjoint siblings simplify
        TestTypeSystem miSystem = new TestTypeSystemBuilder()
                .atom("Any").asTop()
                .atom("None").asBottom()
                .atom("A")
                .atom("B")
                .atom("C").satisfies("A", "B")
                .atom("F").satisfies("A")
                .build();

        miSystem.assertThat("A & ~B").printsLike("A & ~B");
        miSystem.assertThat("C & ~F").printsLike("C");
    }

    @Test
    public void testOptionalAlgebra() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        system.assertThat("String").satisfies("String?");
        system.assertThat("Null").satisfies("String?");
        system.assertThat("Null").notSatisfies("String? & 'foo'"); // User example
    }

    @Test
    public void testManualNullCoalesce() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        OwnedTypeDef t1 = system.typeExpression("String | Null");
        OwnedTypeDef t2 = system.typeExpression("String");
        OwnedTypeDef nullType = (OwnedTypeDef) system.find("Null").orElseThrow();

        // (T1 & ~Null) | T2
        Type result = t1.intersect(nullType.negate()).union(t2);

        system.assertThat(result).satisfies("String");
        system.assertThat("String").satisfies(result.repr());
    }
}
