package dev.akre.covenant.test;

import dev.akre.covenant.api.Type;
import dev.akre.covenant.api.TypeAttribute;
import dev.akre.covenant.api.TypeSystem;
import dev.akre.covenant.api.TypeUtilities;
import dev.akre.covenant.types.ApplicableDef;
import dev.akre.covenant.types.BottomType;
import dev.akre.covenant.types.NominalDef;
import dev.akre.covenant.types.OwnedTypeDef;
import dev.akre.covenant.types.TopType;
import dev.akre.covenant.types.TypeDef;
import dev.akre.covenant.types.TypeEngine;
import dev.akre.covenant.types.TypeParser;
import dev.akre.covenant.types.TypeSystemUtils;
import dev.akre.test.LexicalAssert;
import dev.akre.test.Tokenizer;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * An implementation of {@link TypeEngine} designed for testing, providing fluent AssertJ-style assertions.
 *
 * <p>Assertion methods fall into two categories:
 * <ul>
 *   <li><b>Inhabited assertions</b> ({@code satisfies}, {@code notSatisfies}, {@code satisfiedBy},
 *       {@code notSatisfiedBy}, {@code equivalentTo}, {@code notEquivalentTo}, {@code evaluatesTo})
 *       guard both sides against {@code bottom} to prevent vacuous false-positive passes.</li>
 *   <li><b>Lattice-order assertions</b> ({@code isSubtypeOf}, {@code isSupertypeOf}) check the pure
 *       mathematical subtype relation where {@code bottom <= T} holds for all {@code T}.</li>
 * </ul>
 * Use {@code isBottom()} / {@code isNotBottom()} whenever {@code bottom} is the expected or forbidden result.
 */
public class TestTypeSystem implements TypeEngine {
    public static final Tokenizer COVENANT_TOKENIZER = Tokenizer.ofRegex(
            Pattern.compile("""
                    (?x)
                    "(?:\\\\\\\\\"|[^"])*"     # 1. Strings
                    |                     # OR
                    [a-zA-Z0-9_]+         # 2. Words (Integers, true, false, null)
                    |                     # OR
                    [^a-zA-Z0-9_\\s]       # 3. Symbols ({}, [], :, ,, ., -)""")
    );

    public static TestTypeSystem of(TypeSystem other) {
        if (other instanceof TypeEngine a) {
            return new TestTypeSystem(a);
        } else {
            throw new IllegalArgumentException();
        }
    }

    private final Map<String, TypeDef> types;
    private final TypeParser parser;
    private final TypeDef top;
    private final TypeDef bottom;
    private final TypeDef nil;
    private final Map<String, Set<NominalDef>> concreteDescendantsByAbstract;

    protected TestTypeSystem(TypeEngine other) {
        this(other.typeDefs(), other.parser());
    }

    TestTypeSystem(Map<String, TypeDef> foreignTypes, TypeParser parser) {
        this.types = new HashMap<>(foreignTypes);
        this.parser = parser;
        this.top = types.values().stream().filter(TopType.class::isInstance).findFirst().orElseThrow();
        this.bottom = types.values().stream().filter(BottomType.class::isInstance).findFirst().orElseThrow();
        this.nil = types.values().stream()
                .filter(t -> t.attributes().contains(TypeAttribute.NULL_SEMANTICS))
                .findFirst()
                .orElse(null);
        this.concreteDescendantsByAbstract = TypeEngine.computeConcreteDescendantsMap(this.types);
    }

    @Override
    public Set<NominalDef> concreteDescendants(NominalDef nominal) {
        Set<NominalDef> cached = concreteDescendantsByAbstract.get(nominal.name());
        return cached != null ? cached : TypeEngine.super.concreteDescendants(nominal);
    }

    @Override
    public Map<String, TypeDef> typeDefs() {
        return types;
    }

    @Override
    public TypeDef topDef() {
        return top;
    }

    @Override
    public TypeDef bottomDef() {
        return bottom;
    }

    @Override
    public TypeDef nilDef() {
        return nil;
    }

    @Override
    public TypeParser parser() {
        return parser;
    }

    public TypeAssertion assertThat(String expression) {
        return new TypeAssertion(parseDef(expression));
    }

    public TypeAssertion assertThat(OwnedTypeDef type) {
        return new TypeAssertion(unwrap(type));
    }

    public TypeAssertion assertThat(Type type) {
        return new TypeAssertion(unwrap(type));
    }

    public TypeAssertion assertThat(TypeDef def) {
        return new TypeAssertion(def);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TypeEngine that)) return false;
        return Objects.equals(this.typeDefs(), that.typeDefs());
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.typeDefs());
    }

    @SuppressWarnings({"UnusedReturnValue", "unused"})
    public class TypeAssertion {
        protected final TypeDef subject;

        TypeAssertion(TypeDef subject) {
            this.subject = subject;
        }

        private void rejectBottom(TypeDef type, String role, String assertionName) {
            if (bottomDef().equals(type)) {
                throw new AssertionError(String.format(
                        "Cannot assert %s when %s is [%s]. Use isBottom() if bottom was expected, or isSubtypeOf()/isSupertypeOf() for lattice laws.",
                        assertionName, role, type.repr()));
            }
        }

        /**
         * Asserts that {@code subject} is inhabited and a subtype of {@code otherExpression}
         * (also required to be inhabited).
         */
        public TypeAssertion satisfies(String otherExpression) {
            TypeDef other = parseDef(otherExpression);
            rejectBottom(subject, "subject", "satisfies");
            rejectBottom(other, "other", "satisfies");
            if (!TestTypeSystem.this.isSubtypeOf(subject, other)) {
                throw new AssertionError(String.format("Expected [%s] to satisfy [%s], but it did not.",
                        subject.repr(), other.repr()));
            }
            return this;
        }

        /**
         * Asserts that {@code subject} is inhabited and NOT a subtype of {@code otherExpression}
         * (also required to be inhabited).
         */
        public TypeAssertion notSatisfies(String otherExpression) {
            TypeDef other = parseDef(otherExpression);
            rejectBottom(subject, "subject", "notSatisfies");
            rejectBottom(other, "other", "notSatisfies");
            if (TestTypeSystem.this.isSubtypeOf(subject, other)) {
                throw new AssertionError(String.format("Expected [%s] NOT to satisfy [%s], but it did.",
                        subject.repr(), other.repr()));
            }
            return this;
        }

        /**
         * Asserts that {@code otherExpression} is inhabited and a subtype of {@code subject}
         * (also required to be inhabited).
         */
        public TypeAssertion satisfiedBy(String otherExpression) {
            TypeDef other = parseDef(otherExpression);
            rejectBottom(subject, "subject", "satisfiedBy");
            rejectBottom(other, "other", "satisfiedBy");
            if (!TestTypeSystem.this.isSubtypeOf(other, subject)) {
                throw new AssertionError(String.format("Expected [%s] to be satisfied by [%s], but it was not.",
                        subject.repr(), other.repr()));
            }
            return this;
        }

        /**
         * Asserts that {@code otherExpression} is inhabited and NOT a subtype of {@code subject}
         * (also required to be inhabited).
         */
        public TypeAssertion notSatisfiedBy(String otherExpression) {
            TypeDef other = parseDef(otherExpression);
            rejectBottom(subject, "subject", "notSatisfiedBy");
            rejectBottom(other, "other", "notSatisfiedBy");
            if (TestTypeSystem.this.isSubtypeOf(other, subject)) {
                throw new AssertionError(String.format("Expected [%s] NOT to be satisfied by [%s], but it was.",
                        subject.repr(), other.repr()));
            }
            return this;
        }

        /**
         * Asserts mutual subtyping between two inhabited types. Rejects {@code bottom} on either side.
         */
        public TypeAssertion equivalentTo(String otherExpression) {
            TypeDef other = parseDef(otherExpression);
            rejectBottom(subject, "subject", "equivalentTo");
            rejectBottom(other, "other", "equivalentTo");
            boolean eq = TestTypeSystem.this.isSubtypeOf(subject, other)
                    && TestTypeSystem.this.isSubtypeOf(other, subject);
            if (!eq) {
                throw new AssertionError(String.format(
                        "\nExpected [%s] to be equivalent to [%s], but it was not.\nSubject isSubtypeOf other: %s\nOther isSubtypeOf subject: %s",
                        subject.repr(), other.repr(),
                        TestTypeSystem.this.isSubtypeOf(subject, other),
                        TestTypeSystem.this.isSubtypeOf(other, subject)));
            }
            return this;
        }

        /**
         * Asserts that two inhabited types are NOT mutually subtypes. Rejects {@code bottom} on either side.
         */
        public TypeAssertion notEquivalentTo(String otherExpression) {
            TypeDef other = parseDef(otherExpression);
            rejectBottom(subject, "subject", "notEquivalentTo");
            rejectBottom(other, "other", "notEquivalentTo");
            boolean eq = TestTypeSystem.this.isSubtypeOf(subject, other)
                    && TestTypeSystem.this.isSubtypeOf(other, subject);
            if (eq) {
                throw new AssertionError(String.format(
                        "Expected [%s] NOT to be equivalent to [%s], but it was.",
                        subject.repr(), other.repr()));
            }
            return this;
        }

        /**
         * Pure lattice-order check ({@code subject <= otherExpression}). Allows {@code bottom} on either side.
         */
        public TypeAssertion isSubtypeOf(String otherExpression) {
            TypeDef other = parseDef(otherExpression);
            if (!TestTypeSystem.this.isSubtypeOf(subject, other)) {
                throw new AssertionError(String.format("Expected [%s] to be a subtype of [%s], but it was not.",
                        subject.repr(), other.repr()));
            }
            return this;
        }

        /**
         * Pure lattice-order check ({@code otherExpression <= subject}). Allows {@code bottom} on either side.
         */
        public TypeAssertion isSupertypeOf(String otherExpression) {
            TypeDef other = parseDef(otherExpression);
            if (!TestTypeSystem.this.isSubtypeOf(other, subject)) {
                throw new AssertionError(String.format("Expected [%s] to be a supertype of [%s], but it was not.",
                        subject.repr(), other.repr()));
            }
            return this;
        }

        public TypeAssertion isBottom() {
            if (!bottomDef().equals(subject)) {
                throw new AssertionError(String.format("Expected [%s] to be bottom, but it was not.", subject.repr()));
            }
            return this;
        }

        public TypeAssertion isNotBottom() {
            if (bottomDef().equals(subject)) {
                throw new AssertionError(String.format("Expected [%s] NOT to be bottom, but it was.", subject.repr()));
            }
            return this;
        }

        public TypeAssertion term(String segment) {
            return new TypeAssertion(TypeSystemUtils.termAt(TestTypeSystem.this, subject, segment));
        }

        public TypeAssertion term(int index) {
            return new TypeAssertion(TypeSystemUtils.termAt(TestTypeSystem.this, subject, String.valueOf(index)));
        }

        /**
         * Scoped term assertion: runs {@code assertions} against the term at {@code segment},
         * then returns {@code this} (the parent assertion) so further sibling terms can be chained.
         */
        @SafeVarargs
        public final TypeAssertion term(String segment, Consumer<TypeAssertion>... assertions) {
            TypeAssertion nested = term(segment);
            for (Consumer<TypeAssertion> assertion : assertions) {
                assertion.accept(nested);
            }
            return this;
        }

        /**
         * Scoped term assertion: runs {@code assertions} against the term at {@code index},
         * then returns {@code this} (the parent assertion) so further sibling terms can be chained.
         */
        @SafeVarargs
        public final TypeAssertion term(int index, Consumer<TypeAssertion>... assertions) {
            TypeAssertion nested = term(index);
            for (Consumer<TypeAssertion> assertion : assertions) {
                assertion.accept(nested);
            }
            return this;
        }

        public ReturnTypeAssertion withArgs(String... args) {
            if (!(subject instanceof ApplicableDef func)) {
                throw new AssertionError("Subject is not a function: " + subject.repr());
            }
            List<TypeDef> argTypes = Arrays.stream(args)
                    .map(TestTypeSystem.this::parseDef)
                    .collect(Collectors.toList());
            return new ReturnTypeAssertion(
                    func.evaluate(TestTypeSystem.this, argTypes),
                    func.overloads(TestTypeSystem.this, argTypes));
        }

        public TypeAssertion evaluatesTo(String otherExpression) {
            return equivalentTo(otherExpression);
        }

        public TypeAssertion printsLike(String expected) {
            LexicalAssert.assertStructuralEquals(COVENANT_TOKENIZER, expected, subject.repr());
            return this;
        }

        public TypeAssertion intersect(String s) {
            return new TypeAssertion(TestTypeSystem.this.intersect(subject, parseDef(s)));
        }

        public TypeAssertion concat(String s) {
            return new TypeAssertion(unwrap(TypeUtilities.concatGenericTypes(wrap(subject), expression(s))));
        }

        public TypeAssertion concat(Type other) {
            return new TypeAssertion(unwrap(TypeUtilities.concatGenericTypes(wrap(subject), other)));
        }

        public TypeAssertion concat(Type.GenericType other) {
            return new TypeAssertion(unwrap(TypeUtilities.concatGenericTypes(wrap(subject), other)));
        }
    }

    public class ReturnTypeAssertion extends TypeAssertion {
        private final List<ApplicableDef.OverloadDef> overloads;

        ReturnTypeAssertion(TypeDef subject, List<ApplicableDef.OverloadDef> overloads) {
            super(subject);
            this.overloads = overloads;
        }

        public ReturnTypeAssertion overloadsTo(String... expectedSignatures) {
            List<String> actualSignatures = overloads.stream()
                    .map(o -> {
                        String params = o.parameters().stream().map(TypeDef::repr).collect(Collectors.joining(", "));
                        return "(" + params + ") -> " + o.returnType().repr();
                    })
                    .toList();

            List<String> expectedList = Arrays.asList(expectedSignatures);

            if (actualSignatures.size() != expectedList.size()) {
                throw new AssertionError(String.format("Expected %d overloads, but found %d.\nExpected: %s\nActual: %s",
                        expectedList.size(), actualSignatures.size(), expectedList, actualSignatures));
            }

            for (int i = 0; i < expectedList.size(); i++) {
                LexicalAssert.assertStructuralEquals(COVENANT_TOKENIZER, expectedList.get(i), actualSignatures.get(i));
            }

            return this;
        }
    }
}
