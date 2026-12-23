# Covenant Type System Library

A flexible type inference and validation library for Java that enables static type checking of expressions represented 
as Abstract Syntax Trees (ASTs). Build custom type systems with inheritance, generics, function overloading, and 
advanced type operations like union and intersection types.

## Overview

This library provides a framework for defining custom type systems with rich type relationships and automatically
inferring the types of variables based on their expressions. It's particularly useful for building domain-specific
languages, query engines, configuration validators, or any system that needs compile-time type safety for dynamically
constructed expressions.

## Features

* **Declarative Type System Definition**: Build type systems using a fluent builder API
* **Type Hierarchy**: Subtype relationships and aliasing
* **Structured Types**: Arrays, objects, and scalars with constructors
* **Advanced Type Operations**: Union types, intersection types, negation, optional types
* **Type Inference**: Automatically calculate and verify result types

## Installation

```xml
<dependency>
    <groupId>dev.akre.covenant</groupId>
    <artifactId>typesystem-core</artifactId>
    <version>0.1.18-SNAPSHOT</version>
</dependency>
```

## Quick Start

```java
import dev.akre.covenant.types.TestTypeSystemBuilder;
import dev.akre.covenant.types.TestTypeSystem;

// Build the type system
TestTypeSystem system = new TestTypeSystemBuilder()
    .atom("String")
    .atom("Number")
    .atom("Int").satisfies("Number")
    .build();

system.assertThat("Int").satisfies("Number");
system.assertThat("String | Int").satisfies("String | Number");
```

## JSON Type System Example

A complete type system built for JSON is already provided:

```java
import dev.akre.covenant.api.TypeSystem;
import dev.akre.covenant.types.JsonTypeSystem;
import dev.akre.covenant.types.TestTypeSystem;
import dev.akre.covenant.types.TestTypeSystemBuilder;

TypeSystem json = JsonTypeSystem.INSTANCE;

assertTrue(json.type("Float").isAssignableFrom(json.type("Int")));

// You can also extend it!
TestTypeSystem extendedSystem = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE)
        .typeAlias("FooString", "String & 'foo'")
        .build();

extendedSystem.assertThat("FooString").satisfies("String");
```

## Advanced Operations

### Intersections and Unions

```java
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
TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE)
    .atom("Decimal")
    .atom("CurrencyCode")
    .atom("Scalar").positionalPattern().minParams(2)
    .build();

system.assertThat("Scalar<Decimal, 'USD'>").term(0).satisfies("Decimal");
system.assertThat("Scalar<Decimal, 'USD'>").term(1).satisfies("'USD'");
```

### Quoted Identifiers

```java
TestTypeSystem system = new TestTypeSystemBuilder(JsonTypeSystem.INSTANCE)
    .atom("SomeQuotedName")
    .typeAlias("QuotedAlias", "'SomeQuotedName'")
    .build();

system.assertThat("Object<'1': Int, 'name': String>")
    .term("'1'").satisfies("Int")
    .term("'name'").satisfies("String");
```
