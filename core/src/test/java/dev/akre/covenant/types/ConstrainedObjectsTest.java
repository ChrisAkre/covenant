package dev.akre.covenant.types;

import dev.akre.covenant.test.TestTypeSystem;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import static dev.akre.covenant.test.TypeAssertions.*;

/// Tests for pattern-keyed (regex-constrained) object properties such as
/// `Object<[matches /^prefix/]: Int, ...>`.
public class ConstrainedObjectsTest {

    public static final TestTypeSystem SYSTEM = TestTypeSystem.of(JsonTypeSystem.INSTANCE);

    // =========================================================================
    // Subtyping
    // =========================================================================

    @Test
    public void testConstrainedSubtyping() {
        // Exact constraint equivalence & depth subtyping
        SYSTEM.assertThat("Object<[matches \"^ext_\"]: Int>")
                .satisfies("Object<[matches \"^ext_\"]: Int>")
                .satisfies("Object<[matches \"^ext_\"]: Number>");
        SYSTEM.assertThat("Object<[matches \"^ext_\"]: Number>")
                .notSatisfies("Object<[matches \"^ext_\"]: Int>");

        // Named property satisfies broad regex constraint
        SYSTEM.assertThat("Object<'foo': Int>")
                .satisfies("Object<[matches /.*/]: Number, ...>");
        SYSTEM.assertThat("Object<'foo': String>")
                .notSatisfies("Object<[matches /.*/]: Int, ...>");

        // Narrower regex satisfies broader regex
        SYSTEM.assertThat("Object<[matches /^a/]: Int>")
                .satisfies("Object<[matches /.*/]: Int, ...>");
        SYSTEM.assertThat("Object<[matches /^pre.*/]: Int>")
                .satisfies("Object<[matches /.*/]: Int, ...>");
    }

    // =========================================================================
    // Algebra (Exact, Cross-Pattern, and Unions)
    // =========================================================================

    @Test
    public void testConstrainedAlgebra() {
        // Exact constraint matches
        SYSTEM.assertThat("Object<[matches \"^ext_\"]: Int> | Object<[matches \"^ext_\"]: String>")
                .isEquivalentTo("Object<[matches \"^ext_\"]: Int | String>");
        SYSTEM.assertThat("Object<[matches \"^ext_\"]: Int> & Object<[matches \"^ext_\"]: String>")
                .isBottom();

        // Multiple exact constraints
        SYSTEM.assertThat("Object<[matches \"^a_\"]: Int, [matches \"^b_\"]: Int>")
                .intersect("Object<[matches \"^a_\"]: Number, [matches \"^b_\"]: Number>")
                .isEquivalentTo("Object<[matches \"^a_\"]: Int, [matches \"^b_\"]: Int>");
        SYSTEM.assertThat("Object<[matches \"^a_\"]: Int, [matches \"^b_\"]: Int> | Object<[matches \"^a_\"]: String, [matches \"^b_\"]: String>")
                .isEquivalentTo("Object<[matches \"^a_\"]: Int | String, [matches \"^b_\"]: Int | String>");

        // Different patterns remain separate
        SYSTEM.assertThat("Object<[matches \"^a_\"]: Int, ...> & Object<[matches \"^b_\"]: String, ...>")
                .isEquivalentTo("Object<[matches \"^a_\"]: Int, [matches \"^b_\"]: String, ...>");
        SYSTEM.assertThat("Object<[matches \"^a_\"]: Int> | Object<[matches \"^b_\"]: Int>")
                .isEquivalentTo("Object<[matches \"^a_\"]: Int> | Object<[matches \"^b_\"]: Int>");
    }

    @Test
    public void testNamedAndConstrainedIntersection() {
        // 'foo' must be both Int and String -> Bottom
        SYSTEM.assertThat("Object<'foo': Int, ...> & Object<[matches /.*/]: String, ...>")
                .isBottom();

        // 'foo' must be both Int and Number -> Int
        SYSTEM.assertThat("Object<'foo': Int, ...> & Object<[matches /.*/]: Number, ...>")
                .isEquivalentTo("Object<[matches /.*/]: Number, 'foo': Int, ...>");

        // Cross-constrained intersection
        SYSTEM.assertThat("Object<'foo': Int, 'bar': String, ...> & Object<[matches /^f.*/]: Number, ...>")
                .isEquivalentTo("Object<[matches /^f.*/]: Number, 'foo': Int, 'bar': String, ...>");

        // Distributing intersection over union with constraints
        SYSTEM.assertThat("(Object<'foo': Int, ...> | Object<'bar': Int, ...>) & Object<[matches /.*/]: Number, ...>")
                .isEquivalentTo("Object<[matches /.*/]: Number, 'foo': Int, ...> | Object<[matches /.*/]: Number, 'bar': Int, ...>");
    }

    // =========================================================================
    // Overlapping Regex & Nested Spread Intersections
    // =========================================================================

    @Test
    public void testRegexOverlapIntersection() {
        // Properties matching both /^a/ and /b$/ (e.g. "ab") must satisfy both Int and String -> Bottom
        SYSTEM.assertThat("Object<[matches /^a/]: Int, ...> & Object<[matches /b$/]: String, ...>")
                .term("ab", isBottom());

        // [ab]+ and [bc]+ overlap on "b", "bb", etc.
        SYSTEM.assertThat("Object<[matches /^[ab]+$/]: Int, ...> & Object<[matches /^[bc]+$/]: String, ...>")
                .term("b", isBottom())
                .term("bb", isBottom())
                .term("a", satisfies("Int"))
                .term("c", satisfies("String"));

        // Three-way overlap on "abc": Int & Number & Float -> Int
        SYSTEM.assertThat("Object<[matches /^a.*/]: Number, ...> & Object<[matches /.*b.*/]: Int, ...> & Object<[matches /.*c$/]: Float, ...>")
                .term("abc", isEquivalentTo("Int"));
    }

    @Test
    public void testSpreadAndNestedOverlapIntersection() {
        SYSTEM.assertThat("Object<[matches /.*/]: Object<Range: Number, ...>>")
                .intersect("Object<[matches /.*/]: Object<Id: String, ...>>")
                .isEquivalentTo("Object<[matches /.*/]: Object<Range: Number, Id: String, ...>>");

        SYSTEM.assertThat("Object<[matches /.*/]: Object<a: Int>>")
                .intersect("Object<[matches /.*/]: Object<a: String>>")
                .isBottom();

        SYSTEM.assertThat("Object<[matches /a.*/]: Object<[matches /b.*/]: Int>>")
                .intersect("Object<[matches /a.*/]: Object<[matches /b.*/]: Number>>")
                .isEquivalentTo("Object<[matches /a.*/]: Object<[matches /b.*/]: Int>>");

        String type1 = "Object<[matches /^a.*/]: Object<[matches /^b.*/]: Int, ...>, ...>";
        String type2 = "Object<[matches /.*x$/]: Object<[matches /.*y$/]: String, ...>, ...>";
        SYSTEM.assertThat(type1).intersect(type2)
                .term("ax", term("by", isBottom()));
    }

    @Disabled("Future enhancement: unifying overlapping regex constraints")
    @Test
    public void testComplexRegexConstraintsIntersection() {
        SYSTEM.assertThat("Object<[matches /^prefix/]: Int, ...> & Object<[matches /suffix$/]: Number, ...>")
                .satisfies("Object<[matches /^prefix.*suffix$/]: Int, ...>");
    }

    @Disabled("Future enhancement: unifying disjoint regex constraints")
    @Test
    public void testComplexRegexConstraintsDisjoint() {
        SYSTEM.assertThat("Object<[matches /^a/]: Int, ...> & Object<[matches /^b/]: String, ...>")
                .isEquivalentTo("Object<[matches /^a/]: Int, [matches /^b/]: String, ...>");
    }
}
