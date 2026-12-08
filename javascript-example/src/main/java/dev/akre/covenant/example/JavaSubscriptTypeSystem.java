package dev.akre.covenant.example;

import dev.akre.covenant.api.JsonTypeSystem;
import dev.akre.covenant.api.TypeSystem;
import dev.akre.covenant.api.TypeSystems;

public class JavaSubscriptTypeSystem {
    public static final TypeSystem INSTANCE = TypeSystems.builder(JsonTypeSystem.INSTANCE)
            // Relational / Equality Operators
            .functionAlias("strictEq", "<T>(T, T) -> Bool")
            .functionAlias("gt", "(Number, Number) -> Bool", "(String, String) -> Bool")
            .functionAlias("gte", "(Number, Number) -> Bool", "(String, String) -> Bool")
            .functionAlias("lt", "(Number, Number) -> Bool", "(String, String) -> Bool")
            .functionAlias("lte", "(Number, Number) -> Bool", "(String, String) -> Bool")

            // Arithmetic Operators
            .functionAlias("plus", "(Number, Number) -> Number", "(String, String) -> String", "(String, Any) -> String", "(Any, String) -> String")
            .functionAlias("minus", "(Number, Number) -> Number")
            .functionAlias("times", "(Number, Number) -> Number")
            .functionAlias("divide", "(Number, Number) -> Number")

            // Logical Operators
            .functionAlias("and", "(Bool, Bool) -> Bool")
            .functionAlias("or", "(Bool, Bool) -> Bool")
            .functionAlias("not", "(Bool) -> Bool")

            .build();
}
