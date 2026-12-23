package dev.akre.covenant.types;

import org.junit.jupiter.api.Test;

public class ConstraintsTest {

    @Test
    public void testIntConstraints() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        system.assertThat("gt 0").isEquivalentTo("gt 0");
        system.assertThat("gt 0 | gt 1").isEquivalentTo("gt 0");
        system.assertThat("gt 0 & gt 1").isEquivalentTo("gt 1");
        system.assertThat("gt 0 | eq 1").isEquivalentTo("gt 0");
        system.assertThat("gt 0 | eq 1").notSatisfies("eq 1");
        system.assertThat("gt 0 & eq 1").isEquivalentTo("eq 1");
    }

    @Test
    public void testLiteralConstraints() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        system.assertThat("1 & ( Int & ( gt 0 ) )").isEquivalentTo("Int & (eq 1)");
    }

    @Test
    public void testFloatConstraints() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        system.assertThat("gt 0.5").isEquivalentTo("gt 0.5");
        system.assertThat("gt 0.5 & lt 1.5").isEquivalentTo("gt 0.5 & lt 1.5");
        system.assertThat("1.0").isEquivalentTo("Float & eq 1.0");
        system.assertThat("1.0 & gt 0.5").isEquivalentTo("Float & eq 1.0");
    }

    @Test
    public void testMixedNumericConstraints() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        // Int is a subtype of Float in JsonTypeSystem
        system.assertThat("Int & gt 0.5").isEquivalentTo("Int & gt 0.5");
        system.assertThat("1.0 & Int").isEquivalentTo("Int & eq 1.0");
        system.assertThat("1.5 & Int").isEquivalentTo("bottom");
    }

    @Test
    public void testIntegerConstraintEnforcement() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        // Fractional equality against Int collapses to bottom
        system.assertThat("Int & eq 1.5").isBottom();
        system.assertThat("Int & eq -0.5").isBottom();
        system.assertThat("1.5 & Int").isBottom();

        // Integral floats remain valid when intersected with Int
        system.assertThat("1.0 & Int").isEquivalentTo("1");
        system.assertThat("Int & eq -2.0").isEquivalentTo("-2");

        // Fractional inequality is always satisfied by Int
        system.assertThat("Int & neq 1.5").isEquivalentTo("Int");
        system.assertThat("Int").satisfies("neq 1.5");

        // Bound tightening on positive and negative ranges
        system.assertThat("Int & gt 0.5").isEquivalentTo("Int & gte 1");
        system.assertThat("Int & gt 0").isEquivalentTo("Int & gte 1");
        system.assertThat("Int & gt 0").satisfies("gt 0.5");
        system.assertThat("Int & gte -0.5").isEquivalentTo("Int & gte 0");
        system.assertThat("Int & lte -0.5").isEquivalentTo("Int & lte -1");
        system.assertThat("Int & lt 1").isEquivalentTo("Int & lte 0");

        // Empty integer intervals collapse to bottom
        system.assertThat("Int & gt 0 & lt 1").isBottom();
        system.assertThat("Int & gt 0.5 & lt 1").isBottom();
        system.assertThat("Int & gt -1 & lt 0").isBottom();
        system.assertThat("Int & gte 0.2 & lte 0.8").isBottom();

        // Single-integer intervals collapse to exact equality
        system.assertThat("Int & gt 0 & lt 2").isEquivalentTo("1");
        system.assertThat("Int & gt 0.5 & lt 1.5").isEquivalentTo("1");
        system.assertThat("Int & gte -1.5 & lte -0.5").isEquivalentTo("-1");
        system.assertThat("Int & gte 1 & lte 2 & neq 1").isEquivalentTo("2");
        system.assertThat("Int & gte 1 & lte 2 & neq 1 & neq 2").isBottom();

        // Non-integral numeric types are unaffected
        system.assertThat("Float & eq 1.5").notSatisfies("bottom");
        system.assertThat("Float & gt 0.5 & lt 1").notSatisfies("bottom");
        system.assertThat("Number & eq 1.5").notSatisfies("bottom");

        // Subtypes of an integer atom inherit integer semantics; opt-in respects tabula rasa
        TestTypeSystem custom = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE)
                .atom("Byte").satisfies("Int")
                .atom("Decimal").satisfies("Number")
                .build();

        custom.assertThat("Byte & eq 1.5").isBottom();
        custom.assertThat("Byte & gt 0 & lt 1").isBottom();
        custom.assertThat("Decimal & eq 1.5").notSatisfies("bottom");
    }

    @Test
    public void testStringConstraints() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        system.assertThat("\"foo\"").isEquivalentTo("String & eq \"foo\"");
        system.assertThat("gt \"abc\"").isEquivalentTo("gt \"abc\"");
        system.assertThat("\"abc\" & gt \"abc\"").isEquivalentTo("bottom");
        system.assertThat("\"def\" & gt \"abc\"").isEquivalentTo("String & eq \"def\"");
    }

    @Test
    public void testBooleanConstraints() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        system.assertThat("true").isEquivalentTo("Bool & eq true");
        system.assertThat("false").isEquivalentTo("Bool & eq false");
        system.assertThat("true & false").isEquivalentTo("bottom");
        system.assertThat("true & eq true").isEquivalentTo("Bool & eq true");
        system.assertThat("true & neq true").isEquivalentTo("bottom");
    }

    @Test
    public void testRegexConstraints() {
        TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE).build();

        system.assertThat("matches \"^foo.*\"").isEquivalentTo("matches \"^foo.*\"");
        system.assertThat("nmatches \"^foo.*\"").isEquivalentTo("nmatches \"^foo.*\"");

        system.assertThat("\"foobar\"").satisfies("matches \"^foo.*\"");
        system.assertThat("\"barfoo\"").notSatisfies("matches \"^foo.*\"");

        system.assertThat("\"foobar\"").notSatisfies("nmatches \"^foo.*\"");
        system.assertThat("\"barfoo\"").satisfies("nmatches \"^foo.*\"");

        system.assertThat("\"foobar\" & matches \"^foo.*\"").isEquivalentTo("String & eq \"foobar\"");
        system.assertThat("\"barfoo\" & matches \"^foo.*\"").isEquivalentTo("bottom");

        system.assertThat("matches \"^foo.*\" & nmatches \"^foo.*\"").isEquivalentTo("bottom");
    }
}
