package dev.akre.covenant.types;

import dev.akre.covenant.test.TestTypeSystem;
import dev.akre.covenant.test.TestTypeSystemBuilder;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

public class BoundedUniverseExhaustionTest {

    @Test
    public void testGlobalNominalUniverseWithSubsumption() {
        TestTypeSystem system = new TestTypeSystemBuilder()
                .atom("top").asTop()
                .atom("bottom").asBottom()
                .atom("String")
                .atom("Number")
                .atom("Float").satisfies("Number")
                .atom("Int").satisfies("Number", "Float")
                .build();

        // ~Number subsumes ~Float and ~Int, so ~Number & ~String exhausts the entire universe
        system.assertThat("~Number & ~String").isBottom();
        system.assertThat("top").satisfies("Number | String");

        // Excluding only Int and String leaves Float and Number
        system.assertThat("~Int & ~String").isNotBottom();
    }

    @Test
    public void testAbstractNominalSubUniverseWithUnrelatedAtoms() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE)
                .atom("Shape").asAbstract()
                .atom("Polygon").asAbstract().satisfies("Shape")
                .atom("Circle").satisfies("Shape")
                .atom("Triangle").satisfies("Polygon")
                .atom("Square").satisfies("Polygon")
                .build();

        // Even with String/Int/Bool/etc. in the system, Shape's sub-universe is exhausted
        system.assertThat("Shape & ~Circle & ~Triangle & ~Square").isBottom();
        system.assertThat("Shape & ~Polygon & ~Circle").isBottom();
        system.assertThat("Polygon & ~Triangle & ~Square").isBottom();

        // Exhaustiveness checking via subtyping
        system.assertThat("Shape").satisfies("Circle | Polygon");
        system.assertThat("Shape").satisfies("Circle | Triangle | Square");
        system.assertThat("Shape & ~Circle").satisfies("Polygon");
        system.assertThat("Polygon & ~Triangle").satisfies("Square");

        // Partial exclusion must NOT collapse
        system.assertThat("Shape & ~Circle").isNotBottom();
        system.assertThat("Polygon & ~Triangle").isNotBottom();
    }

    @Test
    public void testAbstractNumericHierarchyVsConcreteJsonNumber() {
        // In JsonTypeSystem, Number is concrete (open), so Number & ~Int & ~Float stays inhabited
        TestTypeSystem json = TestTypeSystem.of(JsonTypeSystem.INSTANCE);
        json.assertThat("Number & ~Int & ~Float").isNotBottom();

        // When a host language explicitly marks a numeric parent abstract, it exhausts cleanly
        TestTypeSystem sealedNum = new TestTypeSystemBuilder()
                .atom("top").asTop()
                .atom("bottom").asBottom()
                .atom("String")
                .atom("Num").asAbstract()
                .atom("Float").satisfies("Num")
                .atom("Int").satisfies("Num", "Float")
                .build();

        sealedNum.assertThat("Num & ~Int & ~Float").isBottom();
        sealedNum.assertThat("Num & ~Float").isBottom();
        sealedNum.assertThat("Num").satisfies("Int | Float");
        sealedNum.assertThat("Num & ~Int").isNotBottom();
    }

    @Test
    public void testBooleanClosedDomainExhaustionAndNarrowing() {
        TestTypeSystem system = TestTypeSystem.of(JsonTypeSystem.INSTANCE);

        // Exhaustion
        system.assertThat("Bool & true & false").isBottom();
        system.assertThat("Bool & ~true & ~false").isBottom();
        system.assertThat("Bool & neq true & neq false").isBottom();
        system.assertThat("Bool").isEquivalentTo("true | false");

        // Single-survivor narrowing
        system.assertThat("Bool & ~true")
                .printsLike("Bool & false")
                .isEquivalentTo("false");
        system.assertThat("Bool & ~false")
                .printsLike("Bool & true")
                .isEquivalentTo("true");

        // Bare neq true without Bool must NOT rewrite to eq false, and String & ~true stays String
        system.assertThat("neq true").printsLike("neq true");
        system.assertThat("String & ~true").isEquivalentTo("String");

        // Subtypes of Bool inherit the boolean closed domain
        TestTypeSystem sub = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE)
                .atom("Flag").satisfies("Bool")
                .build();
        sub.assertThat("Flag & ~true & ~false").isBottom();
        sub.assertThat("Flag & ~true").isEquivalentTo("Flag & false");
    }

    @Test
    public void testBrandedNominalSymbolEnum() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE)
                .atom("Planets")
                .closedDomain(
                        "'MERCURY'", "'VENUS'", "'EARTH'", "'MARS'", "'JUPITER'",
                        "'SATURN'", "'URANUS'", "'NEPTUNE'", "'PLUTO'")
                .atom("Deities")
                .closedDomain("'JUPITER'", "'MARS'", "'VENUS'")
                .build();

        // Membership & out-of-domain rejection
        system.assertThat("Planets & 'PLUTO'").satisfies("Planets").satisfies("'PLUTO'");
        system.assertThat("Planets & 'KRYPTON'").isBottom();

        // Nominal isolation between concrete enums
        system.assertThat("'PLUTO'").notSatisfies("Planets");
        system.assertThat("Deities & 'JUPITER'").notSatisfies("Planets & 'JUPITER'");
        system.assertThat("Planets & Deities").isBottom();

        // Exhaustion
        system.assertThat(
                        "Planets & ~'MERCURY' & ~'VENUS' & ~'EARTH' & ~'MARS' & ~'JUPITER'"
                                + " & ~'SATURN' & ~'URANUS' & ~'NEPTUNE' & ~'PLUTO'")
                .isBottom();
        system.assertThat("Planets")
                .satisfies(
                        "'MERCURY' | 'VENUS' | 'EARTH' | 'MARS' | 'JUPITER'"
                                + " | 'SATURN' | 'URANUS' | 'NEPTUNE' | 'PLUTO'");

        // Single-survivor narrowing (combining with disjoint negation simplification)
        system.assertThat(
                        "Planets & ~'MERCURY' & ~'VENUS' & ~'EARTH' & ~'MARS' & ~'JUPITER'"
                                + " & ~'SATURN' & ~'URANUS' & ~'NEPTUNE'")
                .printsLike("'PLUTO' & Planets")
                .isEquivalentTo("Planets & 'PLUTO'");

        // Constraint interaction on enum symbols
        system.assertThat("Planets & matches /^Z/").isBottom();
        system.assertThat("Planets & matches /^PLU/").printsLike("'PLUTO' & Planets");
    }

    @Test
    public void testBrandedStringEnum() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE)
                .atom("Status")
                .satisfies("String")
                .closedDomain("eq \"active\"", "eq \"inactive\"")
                .build();

        // Branded string enum is a subtype of String and of its literal union, but raw strings are not Status
        system.assertThat("Status").satisfies("String");
        system.assertThat("Status").satisfies("\"active\" | \"inactive\"");
        system.assertThat("\"active\"").notSatisfies("Status");

        // Out-of-domain rejection, exhaustion, and single-survivor narrowing
        system.assertThat("Status & \"deleted\"").isBottom();
        system.assertThat("Status & ~\"active\" & ~\"inactive\"").isBottom();
        system.assertThat("Status & ~\"active\"")
                .printsLike("\"inactive\" & Status")
                .isEquivalentTo("Status & \"inactive\"");
        system.assertThat("Status & matches /^z/").isBottom();
    }

    @Test
    public void testUnbrandedStringEnumAndRepr() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE)
                .atom("MyEnum")
                .asAbstract()
                .satisfies("String")
                .closedDomain("\"a\"", "\"b\"")
                .atom("EnumBC")
                .asAbstract()
                .satisfies("String")
                .closedDomain("\"b\"", "\"c\"")
                .atom("EnumCD")
                .asAbstract()
                .satisfies("String")
                .closedDomain("\"c\"", "\"d\"")
                .typeAlias("AliasEnum", "(String & eq 'a') | (String & eq 'b')")
                .build();

        // Bidirectional equivalence with literal union
        system.assertThat("MyEnum").isEquivalentTo("\"a\" | \"b\"");
        system.assertThat("\"a\"").satisfies("MyEnum");
        system.assertThat("\"b\"").satisfies("MyEnum");
        system.assertThat("\"c\"").notSatisfies("MyEnum");

        // Exhaustion & narrowing
        system.assertThat("MyEnum & ~\"a\" & ~\"b\"").isBottom();
        system.assertThat("MyEnum & \"c\"").isBottom();
        system.assertThat("MyEnum & ~\"a\"").isEquivalentTo("\"b\"");

        // "a" | "b" must NOT repr to MyEnum or AliasEnum
        assertEquals("MyEnum", system.expression("MyEnum").repr());
        String unionRepr = system.expression("\"a\" | \"b\"").repr();
        assertFalse(unionRepr.contains("MyEnum"), "Literal union must not repr as MyEnum, got: " + unionRepr);
        assertFalse(unionRepr.contains("AliasEnum"), "Literal union must not repr as AliasEnum, got: " + unionRepr);

        // Intersecting two unbranded string enums
        system.assertThat("MyEnum & EnumBC").isEquivalentTo("\"b\"");
        system.assertThat("MyEnum & EnumCD").isBottom();

        // Alias-based string enum continues to exhaust via DNF
        system.assertThat("AliasEnum & ~\"a\" & ~\"b\"").isBottom();
        system.assertThat("AliasEnum").isEquivalentTo("\"a\" | \"b\"");
    }
}
