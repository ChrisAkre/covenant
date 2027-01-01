package dev.akre.covenant.types;

import dev.akre.covenant.api.Type;
import dev.akre.covenant.test.TestTypeSystem;
import dev.akre.covenant.test.TestTypeSystemBuilder;
import org.junit.jupiter.api.Test;

/**
 * Halo specification test connecting formal type theory (Boolean lattices, subtyping,
 * set-theoretic negation, and variance) to Covenant's type engine.
 *
 * <h2>How Covenant maps to type theory</h2>
 * <ul>
 *   <li><b>Types as sets:</b> Every type denotes a set of runtime values. {@code top} is the
 *       universal set; {@code bottom} is the empty set (contradiction / uninhabited type).</li>
 *   <li><b>Subtyping ({@code <=}):</b> {@code A <= B} holds iff every value in {@code A} is
 *       also in {@code B}, equivalently {@code A & ~B == bottom}. In tests, use
 *       {@code isSubtypeOf} / {@code isSupertypeOf} for pure lattice laws where {@code bottom}
 *       is expected, and {@code satisfies} / {@code equivalentTo} for inhabited types.</li>
 *   <li><b>Boolean algebra:</b> Unions ({@code |}) are least upper bounds (join), intersections
 *       ({@code &}) are greatest lower bounds (meet), and negation ({@code ~}) is set complement.
 *       Together they satisfy distributivity, involution, and De Morgan's laws.</li>
 *   <li><b>Closed nominal universe:</b> Concrete nominal atoms are mutually disjoint by default
 *       ({@code String & Int == bottom}), and the complement of an abstract nominal atom
 *       distributes over its descendants ({@code ~Shape == ~Circle & ~Square}).</li>
 *   <li><b>Multiple inheritance:</b> When an atom satisfies multiple parents, the meet
 *       {@code A & B} resolves to the union of their greatest lower bounds.</li>
 *   <li><b>Function variance:</b> Arrows {@code (P) -> R} are contravariant in parameters
 *       ({@code P}) and covariant in return types ({@code R}).</li>
 * </ul>
 */
public class TypeTheoryTest {

    // =========================================================================
    // 1. Lattice Axioms (Partial Order, Join, Meet, Distributivity, Complements)
    // =========================================================================

    @Test
    public void testLatticeAxioms() {
        TestTypeSystem system = new TestTypeSystemBuilder()
                .atom("top").asTop()
                .atom("bottom").asBottom()
                .atom("A")
                .atom("B")
                .atom("C")
                .build();

        // Reflexivity
        system.assertThat("A").isSubtypeOf("A");

        // Universal set (top)
        system.assertThat("A").isSubtypeOf("top");
        system.assertThat("top").isSubtypeOf("top");
        system.assertThat("top").notSatisfies("A");

        // Empty set (bottom / contradiction): bottom <= T for all T, and A </= bottom for inhabited A
        system.assertThat("bottom").isSubtypeOf("A");
        system.assertThat("bottom").isSubtypeOf("bottom");
        system.assertThat("bottom").isBottom();
        org.junit.jupiter.api.Assertions.assertFalse(
                system.isSubtypeOf(system.parseDef("A"), system.bottomDef()),
                "Inhabited atom A must not be a subtype of bottom");
        system.assertThat("top").isSupertypeOf("bottom");

        // Unions (Least Upper Bound / join)
        system.assertThat("A").satisfies("A | B");
        system.assertThat("B").satisfies("A | B");
        system.assertThat("A | B").notSatisfies("A");
        system.assertThat("A | A").equivalentTo("A");
        system.assertThat("A | B").equivalentTo("B | A");
        system.assertThat("A | bottom").equivalentTo("A");
        system.assertThat("A | top").equivalentTo("top");

        // Intersections (Greatest Lower Bound / meet)
        system.assertThat("A & B").isSubtypeOf("A");
        system.assertThat("A & B").isSubtypeOf("B");
        org.junit.jupiter.api.Assertions.assertFalse(
                system.isSubtypeOf(system.parseDef("A"), system.parseDef("A & B")),
                "A must not be a subtype of A & B");
        system.assertThat("A & A").equivalentTo("A");
        system.assertThat("A & B").isSubtypeOf("B & A");
        system.assertThat("A & top").equivalentTo("A");
        system.assertThat("A & bottom").isBottom();

        // Distributivity
        system.assertThat("A & (B | C)").isSubtypeOf("(A & B) | (A & C)");
        system.assertThat("(A & B) | (A & C)").isSubtypeOf("A & (B | C)");
        system.assertThat("A | (B & C)").equivalentTo("(A | B) & (A | C)");

        // Negation & complements
        system.assertThat("~(~A)").equivalentTo("A");
        system.assertThat("~top").isBottom();
        system.assertThat("~bottom").equivalentTo("top");
        system.assertThat("A & ~A").isBottom();
        system.assertThat("top").satisfies("A | ~A");

        // Contrapositive: A <= A | B implies ~(A | B) <= ~A
        system.assertThat("~(A | B)").satisfies("~A");
        system.assertThat("~A").notSatisfies("~(A | B)");

        // De Morgan's laws
        system.assertThat("~(A | B)").equivalentTo("~A & ~B");
        system.assertThat("~(A & B)").equivalentTo("~A | ~B");
    }

    @Test
    public void testJsonIdentitiesAndDisjointAtoms() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        // Self-satisfaction
        system.assertThat("String").satisfies("String");
        system.assertThat("'foo'").satisfies("'foo'");
        system.assertThat("top").satisfies("top");

        // Top and Bottom aliases
        system.assertThat("bottom").isBottom();
        system.assertThat("String").satisfies("top");
        system.assertThat("Any").satisfies("top");
        system.assertThat("top").satisfies("Any");
        system.assertThat("bottom").isSubtypeOf("Any");

        // Disjoint concrete atoms have an empty intersection
        system.assertThat("String & Int").isBottom();

        // Union & intersection membership on concrete types
        system.assertThat("String").satisfies("String | Int");
        system.assertThat("Int").satisfies("String | Int");
        system.assertThat("String | Int").satisfiedBy("String");
        system.assertThat("Bool").notSatisfies("String | Int");

        system.assertThat("String & 'foo'").satisfies("String");
        system.assertThat("String & 'foo'").satisfies("'foo'");
        system.assertThat("String").notSatisfies("String & 'foo'");

        system.assertThat("Null & ~Null").isBottom();
        system.assertThat("String & ~Null")
                .printsLike("String")
                .equivalentTo("String");
    }

    // =========================================================================
    // 2. Simplification, Optionality, and Null Coalescing
    // =========================================================================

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

        // Union dual: if A & B = bottom, then A <= ~B, so A | ~B simplifies to ~B
        system.assertThat("String | ~Null").printsLike("~Null");
        system.assertThat("(String & 'foo') | ~Null").printsLike("~Null");
        system.assertThat("Int | ~Number").printsLike("Int | ~Number");

        // Multiple inheritance: overlapping ancestors preserve negation; disjoint siblings simplify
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
    public void testOptionalAndNullCoalesceAlgebra() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        // Optional shorthand: T? == T | Null
        system.assertThat("String").satisfies("String?");
        system.assertThat("Null").satisfies("String?");
        system.assertThat("Null").notSatisfies("String? & 'foo'");

        // Manual null-coalesce: (T1 & ~Null) | T2
        Type t1 = system.expression("String | Null");
        Type t2 = system.expression("String");
        Type nullType = system.find("Null").orElseThrow();
        Type result = t1.intersect(nullType.negate()).union(t2);
        system.assertThat(result).equivalentTo("String");
    }

    // =========================================================================
    // 3. Literal Orthogonality & Closed Nominal Universe
    // =========================================================================

    @Test
    public void testLiteralOrthogonality() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        system.assertThat("'foo'").notSatisfies("'bar'");
        system.assertThat("'foo'").notSatisfies("String"); // Symbols are orthogonal to Strings
    }

    @Test
    public void testClosedNominalUniverse() {
        TestTypeSystem system = new TestTypeSystemBuilder()
                .atom("top").asTop()
                .atom("bottom").asBottom()
                .atom("A")
                .atom("B")
                .atom("C")
                .build();

        system.assertThat("~A").satisfies("B | C");
        system.assertThat("~A & ~B").satisfies("C");
        system.assertThat("~A & ~B & ~C").isBottom();
    }

    @Test
    public void testAbstractNominalInversion() {
        TestTypeSystem shallow = new TestTypeSystemBuilder()
                .atom("Any").asTop()
                .atom("Nothing").asBottom()
                .atom("Shape").asAbstract()
                .atom("Circle").satisfies("Shape")
                .atom("Square").satisfies("Shape")
                .atom("Label")
                .build();

        // If Shape is abstract, ~Shape == ~(Circle | Square) == ~Circle & ~Square (both equal Label)
        shallow.assertThat("~Shape").equivalentTo("~Circle & ~Square");

        // When Circle and Square exhaust the entire universe, ~Shape collapses to bottom
        TestTypeSystem exhausted = new TestTypeSystemBuilder()
                .atom("Any").asTop()
                .atom("Nothing").asBottom()
                .atom("Shape").asAbstract()
                .atom("Circle").satisfies("Shape")
                .atom("Square").satisfies("Shape")
                .build();
        exhausted.assertThat("~Shape").isBottom();

        TestTypeSystem deep = new TestTypeSystemBuilder()
                .atom("Any").asTop()
                .atom("Nothing").asBottom()
                .atom("Shape").asAbstract()
                .atom("Polygon").asAbstract().satisfies("Shape")
                .atom("Circle").satisfies("Shape")
                .atom("Triangle").satisfies("Polygon")
                .atom("Square").satisfies("Polygon")
                .atom("Label")
                .build();

        deep.assertThat("~Polygon").equivalentTo("~Triangle & ~Square");
        deep.assertThat("~Shape").equivalentTo("~Triangle & ~Square & ~Circle");
    }

    // =========================================================================
    // 4. Multiple Inheritance & Greatest Lower Bounds
    // =========================================================================

    @Test
    public void testMultipleInheritanceAndGLB() {
        TestTypeSystem system = new TestTypeSystemBuilder()
                .atom("Any").asTop()
                .atom("None").asBottom()
                .atom("A").asAbstract()
                .atom("B").asAbstract()
                .atom("D").asAbstract()
                .atom("C").satisfies("A", "B")
                .atom("E").satisfies("C", "D")
                .atom("F").satisfies("A")
                .build();

        // Direct, cross-branch, and indirect multiple inheritance
        system.assertThat("A & B").equivalentTo("C");
        system.assertThat("C & D").equivalentTo("E");
        system.assertThat("A & D").equivalentTo("E");

        // Disjoint branches sharing an ancestor collapse to bottom
        system.assertThat("C & F").isBottom();

        // Multiple independent GLBs form a union
        TestTypeSystem diamond = new TestTypeSystemBuilder()
                .atom("Any").asTop()
                .atom("None").asBottom()
                .atom("A").asAbstract()
                .atom("B").asAbstract()
                .atom("C").satisfies("A", "B")
                .atom("D").satisfies("A", "B")
                .build();

        diamond.assertThat("A & B").equivalentTo("C | D");
    }

    // =========================================================================
    // 5. Function Subtyping (Variance & Bounds)
    // =========================================================================

    @Test
    public void testFunctionAxioms() {
        TestTypeSystem system = new TestTypeSystemBuilder()
                .atom("top").asTop()
                .atom("bottom").asBottom()
                .atom("A")
                .atom("B")
                .atom("C")
                .atom("P1")
                .atom("P2")
                .atom("R1")
                .atom("R2")
                .functionAlias("f", "(P1) -> R1", "(P2) -> R2")
                .build();

        // Reflexivity
        system.assertThat("(A) -> B").satisfies("(A) -> B");

        // Covariance in return types: R1 & R2 <= R1 implies (A) -> (R1 & R2) <= (A) -> R1
        system.assertThat("(A) -> (R1 & R2)").isSubtypeOf("(A) -> R1");
        system.assertThat("(A) -> R1").notSatisfies("(A) -> (R1 & R2)");

        // Contravariance in parameter types: P1 <= P1 | P2 implies (P1 | P2) -> B <= (P1) -> B
        system.assertThat("(P1 | P2) -> B").satisfies("(P1) -> B");
        system.assertThat("(P1) -> B").notSatisfies("(P1 | P2) -> B");

        // Universal function bounds:
        // Top function accepts nothing (bottom) and returns anything (top).
        system.assertThat("(A) -> B").satisfies("(bottom) -> top");
        // Bottom function accepts anything (top) and never returns (bottom).
        system.assertThat("(top) -> bottom").isSubtypeOf("(A) -> B");

        // Overloaded function evaluation
        system.assertThat("f").withArgs("P1").evaluatesTo("R1");
        system.assertThat("f").withArgs("P2").evaluatesTo("R2");
        system.assertThat("f").withArgs("P1|P2").evaluatesTo("R1|R2");
    }
}
