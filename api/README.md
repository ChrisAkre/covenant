# Covenant Type System API

The public Java SPI for the Covenant type engine (`typesystem-api`). Depend on this module to define custom type systems,
construct types, parse expressions, and run assignability checks without coupling your code to internal `core` classes.

## Overview

`typesystem-api` exposes the engine boundary as a small set of interfaces and value types discovered at runtime through
`java.util.ServiceLoader` via [`TypeSystems`](src/main/java/dev/akre/covenant/api/TypeSystems.java) and
[`TypeSystemProvider`](src/main/java/dev/akre/covenant/api/TypeSystemProvider.java).

For implementation details (AST/algebra internals, normalization, and test fixtures), see
[`core/README.md`](../core/README.md).

## Features

* **Declarative Type System Definition**: Build type systems using a fluent [`TypeSystemBuilder`](src/main/java/dev/akre/covenant/api/TypeSystemBuilder.java) API
* **Type Hierarchy**: Subtype relationships, closed domains, and type aliasing
* **Structured Types**: Arrays, tuples, objects, and positional constructors
* **Advanced Type Operations**: Union types, intersection types, negation, and optional types
* **Constraints & Functions**: Numeric/string/boolean bounds, regex constraints, length bounds, and overloaded generic functions
* **Schema Support**: Parse Jackson 3 `JsonNode` JSON Schemas with [`JsonSchemaParser`](src/main/java/dev/akre/covenant/api/JsonSchemaParser.java)

## Installation

If you only need the interfaces in a library module, depend on `typesystem-api`:

```xml
<dependency>
    <groupId>dev.akre.covenant</groupId>
    <artifactId>typesystem-api</artifactId>
    <version>0.1.18-SNAPSHOT</version>
</dependency>
```

At runtime, include an implementation such as `typesystem-core` with `runtime` scope so your code stays decoupled from
internal `dev.akre.covenant.types.*` classes:

```xml
<dependency>
    <groupId>dev.akre.covenant</groupId>
    <artifactId>typesystem-core</artifactId>
    <version>0.1.18-SNAPSHOT</version>
    <scope>runtime</scope>
</dependency>
```

## Quick Start

A predefined JSON type system is provided in [`JsonTypeSystem`](src/main/java/dev/akre/covenant/api/JsonTypeSystem.java):

```java
import dev.akre.covenant.api.JsonTypeSystem;
import dev.akre.covenant.api.TypeSystem;
import dev.akre.covenant.api.TypeSystems;

TypeSystem json = JsonTypeSystem.INSTANCE;

assertTrue(json.type("Float").isAssignableFrom(json.type("Int")));

// You can also extend it!
TypeSystem extendedSystem = TypeSystems.builder(JsonTypeSystem.INSTANCE)
        .typeAlias("FooString", "String & 'foo'")
        .build();

assertTrue(extendedSystem.type("String").isAssignableFrom(extendedSystem.type("FooString")));
```

## Custom Type System Example (COBOL)

Use [`TypeSystems.builder()`](src/main/java/dev/akre/covenant/api/TypeSystems.java) to define a custom
[`TypeSystem`](src/main/java/dev/akre/covenant/api/TypeSystem.java) from scratch — for example, modeling a tiny slice
of COBOL's data division:

```java
import dev.akre.covenant.api.TypeSystem;
import dev.akre.covenant.api.TypeSystems;

TypeSystem cobol = TypeSystems.builder()
        .atom("Alphanumeric").supportsTextualBounds() // PIC X
        .atom("Alphabetic").satisfies("Alphanumeric") // PIC A
        .atom("Numeric").supportsNumericBounds()      // PIC 9
        .atom("Comp3").satisfies("Numeric")           // COMP-3 packed decimal
        .atom("CompBinary").asInteger().satisfies("Numeric") // COMP binary integer
        .atom("Table").arrayPattern()                 // OCCURS
        .atom("GroupItem").objectPattern()            // 01/05 record layout
        .typeAlias("PicX10", "Alphanumeric & maxlength 10")
        .typeAlias("Pic9S", "Numeric & gte 0")
        .build();

assertTrue(cobol.type("Numeric").isAssignableFrom(cobol.type("Comp3")));
assertTrue(cobol.type("Alphanumeric").isAssignableFrom(cobol.expression("PicX10")));
assertTrue(cobol.expression("Alphanumeric | Numeric")
        .isAssignableFrom(cobol.expression("Alphabetic | CompBinary")));
```

## Key Types

| Type | Role |
|---|---|
| [`TypeSystems`](src/main/java/dev/akre/covenant/api/TypeSystems.java) | Static `ServiceLoader` entrypoint (`provider()`, `builder()`, `builder(TypeSystem)`) |
| [`TypeSystemProvider`](src/main/java/dev/akre/covenant/api/TypeSystemProvider.java) | SPI implemented by runtime backends such as `typesystem-core` |
| [`TypeSystemBuilder`](src/main/java/dev/akre/covenant/api/TypeSystemBuilder.java) | Fluent builder for atoms, hierarchies, closed domains, patterns, aliases, and functions |
| [`TypeSystem`](src/main/java/dev/akre/covenant/api/TypeSystem.java) | Core engine interface for lookup, expression parsing, assignability, and programmatic construction |
| [`Type`](src/main/java/dev/akre/covenant/api/Type.java) | Opaque handle to a canonical type (`isAssignableFrom`, `union`, `intersect`, `negate`, views) |
| [`TypeParameter`](src/main/java/dev/akre/covenant/api/TypeParameter.java) | Parameter descriptors for constructing generic objects, arrays, and tuples |
| [`JsonTypeSystem`](src/main/java/dev/akre/covenant/api/JsonTypeSystem.java) | Prebuilt standard JSON type system built on `TypeSystems` |
| [`JsonSchemaParser`](src/main/java/dev/akre/covenant/api/JsonSchemaParser.java) | Parses JSON Schema (`JsonNode`) into Covenant `Type` instances |
| [`TypeUtilities`](src/main/java/dev/akre/covenant/api/TypeUtilities.java) | Helpers such as generic container concatenation |
