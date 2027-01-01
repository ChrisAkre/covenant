package dev.akre.covenant.types;

import dev.akre.covenant.test.TestTypeSystem;
import dev.akre.covenant.test.TestTypeSystemBuilder;
import dev.akre.covenant.types.parser.Parser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

public class ConstraintsTest {

    private static final TestTypeSystem SYSTEM = TestTypeSystem.of(JsonTypeSystem.INSTANCE);

    @Test
    public void testIntConstraints() {
        SYSTEM.assertThat("gt 0").equivalentTo("gt 0");
        SYSTEM.assertThat("gt 0 | gt 1").equivalentTo("gt 0");
        SYSTEM.assertThat("gt 0 & gt 1").equivalentTo("gt 1");
        SYSTEM.assertThat("gt 0 | eq 1").equivalentTo("gt 0");
        SYSTEM.assertThat("gt 0 | eq 1").notSatisfies("eq 1");
        SYSTEM.assertThat("gt 0 & eq 1").equivalentTo("eq 1");
    }

    @Test
    public void testLiteralConstraints() {
        SYSTEM.assertThat("1 & ( Int & ( gt 0 ) )").equivalentTo("Int & (eq 1)");
    }

    @Test
    public void testFloatConstraints() {
        SYSTEM.assertThat("gt 0.5").equivalentTo("gt 0.5");
        SYSTEM.assertThat("gt 0.5 & lt 1.5").equivalentTo("gt 0.5 & lt 1.5");
        SYSTEM.assertThat("1.0").equivalentTo("Float & eq 1.0");
        SYSTEM.assertThat("1.0 & gt 0.5").equivalentTo("Float & eq 1.0");
    }

    @Test
    public void testMixedNumericConstraints() {
        // Int is a subtype of Float in JsonTypeSystem
        SYSTEM.assertThat("Int & gt 0.5").equivalentTo("Int & gt 0.5");
        SYSTEM.assertThat("1.0 & Int").equivalentTo("Int & eq 1.0");
        SYSTEM.assertThat("1.5 & Int").isBottom();
    }

    @Test
    public void testIntegerConstraintEnforcement() {
        // Fractional equality against Int collapses to bottom
        SYSTEM.assertThat("Int & eq 1.5").isBottom();
        SYSTEM.assertThat("Int & eq -0.5").isBottom();
        SYSTEM.assertThat("1.5 & Int").isBottom();

        // Integral floats remain valid when intersected with Int
        SYSTEM.assertThat("1.0 & Int").equivalentTo("1");
        SYSTEM.assertThat("Int & eq -2.0").equivalentTo("-2");

        // Fractional inequality is always satisfied by Int
        SYSTEM.assertThat("Int & neq 1.5").equivalentTo("Int");
        SYSTEM.assertThat("Int").satisfies("neq 1.5");

        // Bound tightening on positive and negative ranges
        SYSTEM.assertThat("Int & gt 0.5").equivalentTo("Int & gte 1");
        SYSTEM.assertThat("Int & gt 0").equivalentTo("Int & gte 1");
        SYSTEM.assertThat("Int & gt 0").satisfies("gt 0.5");
        SYSTEM.assertThat("Int & gte -0.5").equivalentTo("Int & gte 0");
        SYSTEM.assertThat("Int & lte -0.5").equivalentTo("Int & lte -1");
        SYSTEM.assertThat("Int & lt 1").equivalentTo("Int & lte 0");

        // Empty integer intervals collapse to bottom
        SYSTEM.assertThat("Int & gt 0 & lt 1").isBottom();
        SYSTEM.assertThat("Int & gt 0.5 & lt 1").isBottom();
        SYSTEM.assertThat("Int & gt -1 & lt 0").isBottom();
        SYSTEM.assertThat("Int & gte 0.2 & lte 0.8").isBottom();

        // Single-integer intervals collapse to exact equality
        SYSTEM.assertThat("Int & gt 0 & lt 2").equivalentTo("1");
        SYSTEM.assertThat("Int & gt 0.5 & lt 1.5").equivalentTo("1");
        SYSTEM.assertThat("Int & gte -1.5 & lte -0.5").equivalentTo("-1");
        SYSTEM.assertThat("Int & gte 1 & lte 2 & neq 1").equivalentTo("2");
        SYSTEM.assertThat("Int & gte 1 & lte 2 & neq 1 & neq 2").isBottom();

        // Non-integral numeric types are unaffected
        SYSTEM.assertThat("Float & eq 1.5").isNotBottom();
        SYSTEM.assertThat("Float & gt 0.5 & lt 1").isNotBottom();
        SYSTEM.assertThat("Number & eq 1.5").isNotBottom();

        // Subtypes of an integer atom inherit integer semantics; opt-in respects tabula rasa
        TestTypeSystem custom = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE)
                .atom("Byte").satisfies("Int")
                .atom("Decimal").satisfies("Number")
                .build();

        custom.assertThat("Byte & eq 1.5").isBottom();
        custom.assertThat("Byte & gt 0 & lt 1").isBottom();
        custom.assertThat("Decimal & eq 1.5").isNotBottom();
    }

    @Test
    public void testStringConstraints() {
        SYSTEM.assertThat("\"foo\"").equivalentTo("String & eq \"foo\"");
        SYSTEM.assertThat("gt \"abc\"").equivalentTo("gt \"abc\"");
        SYSTEM.assertThat("\"abc\" & gt \"abc\"").isBottom();
        SYSTEM.assertThat("\"def\" & gt \"abc\"").equivalentTo("String & eq \"def\"");
        SYSTEM.assertThat("eq \"hello\"").equivalentTo("eq \"hello\"");
        SYSTEM.assertThat("neq \"world\"").equivalentTo("neq \"world\"");
        // Symbols are NOT StringConstraints
        SYSTEM.assertThat("'foo'").equivalentTo("'foo'");
    }

    @Test
    public void testBooleanConstraints() {
        SYSTEM.assertThat("true").equivalentTo("Bool & eq true");
        SYSTEM.assertThat("false").equivalentTo("Bool & eq false");
        SYSTEM.assertThat("true & false").isBottom();
        SYSTEM.assertThat("true & eq true").equivalentTo("Bool & eq true");
        SYSTEM.assertThat("true & neq true").isBottom();
        SYSTEM.assertThat("neq false").equivalentTo("neq false");
        SYSTEM.assertThat("neq true").equivalentTo("neq true");
    }

    @Test
    public void testRegexConstraints() {
        SYSTEM.assertThat("matches \"^foo.*\"").equivalentTo("matches \"^foo.*\"");
        SYSTEM.assertThat("nmatches \"^foo.*\"").equivalentTo("nmatches \"^foo.*\"");
        SYSTEM.assertThat("matches /^b.*/").equivalentTo("matches /^b.*/");

        SYSTEM.assertThat("\"foobar\"").satisfies("matches \"^foo.*\"");
        SYSTEM.assertThat("\"barfoo\"").notSatisfies("matches \"^foo.*\"");

        SYSTEM.assertThat("\"foobar\"").notSatisfies("nmatches \"^foo.*\"");
        SYSTEM.assertThat("\"barfoo\"").satisfies("nmatches \"^foo.*\"");

        SYSTEM.assertThat("\"foobar\" & matches \"^foo.*\"").equivalentTo("String & eq \"foobar\"");
        SYSTEM.assertThat("\"barfoo\" & matches \"^foo.*\"").isBottom();

        SYSTEM.assertThat("matches \"^foo.*\" & nmatches \"^foo.*\"").isBottom();
    }

    @Test
    public void testLengthConstraintsAndMerging() {
        SYSTEM.assertThat("minlength 5").equivalentTo("minlength 5");
        SYSTEM.assertThat("maxlength 10").equivalentTo("maxlength 10");
        SYSTEM.assertThat("length 7").equivalentTo("length 7");
        SYSTEM.assertThat("minitems 3").equivalentTo("minitems 3");
        SYSTEM.assertThat("maxitems 8").equivalentTo("maxitems 8");

        // Intersecting minlength and maxlength
        SYSTEM.assertThat("minlength 2 & maxlength 4").equivalentTo("minlength 2 & maxlength 4");
        SYSTEM.assertThat("minlength 5 & maxlength 10").equivalentTo("minlength 5 & maxlength 10");

        // Overlapping ranges
        SYSTEM.assertThat("minlength 2 & minlength 5").equivalentTo("minlength 5");
        SYSTEM.assertThat("maxlength 10 & maxlength 5").equivalentTo("maxlength 5");

        // Disjoint ranges
        SYSTEM.assertThat("minlength 10 & maxlength 5").isBottom();
    }

    @Test
    public void testConstraintFirstDibs() {
        // "gt" is a constraint keyword, parsed as NumberConstraint(GT, 5) rather than a RefExpr
        TypeExpr expr = SYSTEM.parser().parse("gt 5");
        assertInstanceOf(TypeExpr.ConstraintExpr.class, expr);
        TypeExpr.ConstraintExpr ce = (TypeExpr.ConstraintExpr) expr;
        assertInstanceOf(NumberConstraint.class, ce.constraint());
        assertEquals(ValueConstraint.Operator.GT, ((NumberConstraint) ce.constraint()).operator());
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    public void testReDoSProtection() {
        // RE2J handles catastrophic backtracking patterns like (a+)+$ in linear time
        String maliciousRegex = "(a+)+$";
        String input = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaa!";
        SYSTEM.assertThat("\"" + input + "\"").notSatisfies("matches \"" + maliciousRegex + "\"");
    }

    @Test
    public void testDynamicConstraintInjection() {
        Parser<TypeExpr> customParser = input -> {
            if (input.head().value().equals("#custom")) {
                return new Parser.Success<>(new TypeExpr.SymbolExpr("#custom"), input.tail());
            }
            return new Parser.Failure<>("Not #custom", input);
        };

        TypeEngine customSystem = new TypeSystemBuilderImpl(JsonTypeSystem.INSTANCE)
                .registerConstraint(customParser)
                .build();

        TypeExpr expr = customSystem.parser().parse("#custom");
        assertInstanceOf(TypeExpr.SymbolExpr.class, expr);
        assertEquals("#custom", ((TypeExpr.SymbolExpr) expr).symbol());
    }
}
