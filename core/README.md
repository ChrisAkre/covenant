# Covenant Core Engine

The pure-JVM implementation of the Covenant type engine (`typesystem-core`). It provides the `ServiceLoader` backend
for [`typesystem-api`](../api/README.md), implements the algebraic type representation, normalization, and unification
pipeline, and publishes fluent test fixtures (`typesystem-test-fixtures`).

For consumer-facing Maven coordinates, quick start, and `JsonTypeSystem` usage, see [`api/README.md`](../api/README.md).

## Runtime Dependency

Include `typesystem-core` on the runtime classpath (it depends on `typesystem-api` transitively):

```xml
<dependency>
    <groupId>dev.akre.covenant</groupId>
    <artifactId>typesystem-core</artifactId>
    <version>0.1.18-SNAPSHOT</version>
</dependency>
```

## Architecture & Internals

### SPI Wiring & Engine Boundary

* [`DefaultTypeSystemProvider`](src/main/java/dev/akre/covenant/types/DefaultTypeSystemProvider.java) implements
  `TypeSystemProvider` and is registered in
  [`META-INF/services/dev.akre.covenant.api.TypeSystemProvider`](src/main/resources/META-INF/services/dev.akre.covenant.api.TypeSystemProvider).
* [`TypeEngine`](src/main/java/dev/akre/covenant/types/TypeEngine.java) extends `TypeSystem` and houses the pure
  `TypeDef` algebra methods (including lattice-order `isSubtypeOf`) alongside default `TypeSystem` adapter
  implementations that wrap/unwrap opaque handles.
* [`DefaultTypeEngine`](src/main/java/dev/akre/covenant/types/DefaultTypeEngine.java) is the immutable record storing
  resolved `typeDefs`, the `TypeParser`, `topDef`/`bottomDef`/`nilDef`, and precomputed abstract-to-concrete descendant
  maps used for bounded universe exhaustion.
* [`OwnedTypeDef`](src/main/java/dev/akre/covenant/types/OwnedTypeDef.java) is a sealed wrapper (`Generic`, `Template`,
  `Function`, `Bottom`, `Value`) pairing each canonical `TypeDef` with its owning `TypeEngine` and enforcing ownership
  checks across systems.

### Builders

* [`AbstractTypeSystemBuilder`](src/main/java/dev/akre/covenant/types/AbstractTypeSystemBuilder.java) implements the
  fluent DSL (`atom`, `satisfies`, `closedDomain`, `positionalPattern`, `arrayPattern`, `objectPattern`, `typeAlias`,
  `functionAlias`, `registerConstraint`). On `build()`, it automatically inserts `__unnamed_top__` and
  `__unnamed_bottom__` if none were explicitly declared.
* [`TypeSystemBuilderImpl`](src/main/java/dev/akre/covenant/types/TypeSystemBuilderImpl.java) is the concrete builder
  producing a `DefaultTypeEngine`.

### Type Representation & Constraints

Internal immutable nodes implement [`TypeDef`](src/main/java/dev/akre/covenant/types/TypeDef.java):

* **Lattice & Nominal**: `TopType`, `BottomType`, `AtomType`, `SymbolType`, `TemplateType`, `GenericTypeDef`
* **Algebraic**: `UnionType`, `IntersectionType`, `NegationType`
* **Functions**: `ApplicableDef`, `FunctionType`
* **Constraints**: `ValueConstraint` implementations — `NumberConstraint`, `StringConstraint`, `BooleanConstraint`,
  `RegexConstraint` (backed by RE2J and `dk.brics.automaton`), and `LengthConstraint`

### Parsing, Normalization & Unification

* **Lexer / Parser**: [`Lexer`](src/main/java/dev/akre/covenant/types/parser/Lexer.java),
  [`Parser`](src/main/java/dev/akre/covenant/types/parser/Parser.java), and
  [`TypeParser`](src/main/java/dev/akre/covenant/types/TypeParser.java) parse type expressions into `TypeExpr` ASTs and
  resolve them to `TypeDef` nodes.
* **Algebra & Helpers**: [`NormalizerUtils`](src/main/java/dev/akre/covenant/types/NormalizerUtils.java),
  [`StructuralTypeUtils`](src/main/java/dev/akre/covenant/types/StructuralTypeUtils.java),
  [`TypeSystemUtils`](src/main/java/dev/akre/covenant/types/TypeSystemUtils.java), and
  [`UnificationUtils`](src/main/java/dev/akre/covenant/types/UnificationUtils.java) handle canonicalization,
  intersection/union simplification, greatest lower bounds, and generic unification.
* **Schema & Interop**: `dev.akre.covenant.types.JsonTypeSystem`, `JsonSchemaParser`, and `JavaTypeSystem` /
  `JavaTypeParser`.

## Test Fixtures (`typesystem-test-fixtures`)

`core/src/testFixtures/` publishes [`TestTypeSystem`](src/testFixtures/java/dev/akre/covenant/test/TestTypeSystem.java),
[`TestTypeSystemBuilder`](src/testFixtures/java/dev/akre/covenant/test/TestTypeSystemBuilder.java), and
[`TypeAssertions`](src/testFixtures/java/dev/akre/covenant/test/TypeAssertions.java) in package
`dev.akre.covenant.test`:

```xml
<dependency>
    <groupId>dev.akre.covenant</groupId>
    <artifactId>typesystem-test-fixtures</artifactId>
    <version>0.1.18-SNAPSHOT</version>
    <scope>test</scope>
</dependency>
```

* Inhabited assertions (`satisfies`, `notSatisfies`, `satisfiedBy`, `notSatisfiedBy`, `isEquivalentTo`,
  `isNotEquivalentTo`, `evaluatesTo`) guard against `bottom` on both sides to prevent vacuous passes.
* Pure lattice-order checks use `isSubtypeOf`, `isSupertypeOf`, `isNotSubtypeOf`, and `isNotSupertypeOf` (alongside
  `isBottom` / `isNotBottom`).
* Scoped `term(segment, assertions...)` and `term(index, assertions...)` overloads return the **parent**
  `TypeAssertion`, so multiple field/element checks chain safely.

### Intersections and Unions

```java
import dev.akre.covenant.test.TestTypeSystem;
import dev.akre.covenant.test.TestTypeSystemBuilder;

TestTypeSystem system = new TestTypeSystemBuilder()
    .atom("Float")
    .atom("Int").satisfies("Float")
    .build();

system.assertThat("Int & Float").satisfies("Int");
system.assertThat("Int | Float").satisfies("Float");
```

### Optionals

```java
TestTypeSystem system = new TestTypeSystemBuilder()
    .atom("String")
    .atom("Null").asNull()
    .build();

system.assertThat("String").satisfies("String?");
system.assertThat("Null").satisfies("String?");
```

### Scalars and Positional Constructors

```java
import dev.akre.covenant.api.JsonTypeSystem;
import static dev.akre.covenant.test.TypeAssertions.*;

TestTypeSystem system = TestTypeSystemBuilder.of(JsonTypeSystem.INSTANCE)
    .atom("Decimal")
    .atom("CurrencyCode")
    .atom("Scalar").positionalPattern().minParams(2)
    .build();

system.assertThat("Scalar<Decimal, 'USD'>")
    .term(0, satisfies("Decimal"))
    .term(1, satisfies("'USD'"));
```

### Quoted Identifiers

```java
import static dev.akre.covenant.test.TypeAssertions.*;

TestTypeSystem system = TestTypeSystemBuilder.of(JsonTypeSystem.INSTANCE)
    .atom("SomeQuotedName")
    .typeAlias("QuotedAlias", "'SomeQuotedName'")
    .build();

system.assertThat("Object<'1': Int, 'name': String>")
    .term("'1'", satisfies("Int"))
    .term("'name'", satisfies("String"));
```
