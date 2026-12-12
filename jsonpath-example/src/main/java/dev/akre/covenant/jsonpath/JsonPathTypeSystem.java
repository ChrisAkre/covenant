package dev.akre.covenant.jsonpath;

import dev.akre.covenant.api.JsonTypeSystem;
import dev.akre.covenant.api.TypeSystem;
import dev.akre.covenant.api.TypeSystems;

public class JsonPathTypeSystem {
    public static final TypeSystem INSTANCE = TypeSystems.builder(JsonTypeSystem.INSTANCE)
            // Nodelist generic wrapper
            .atom("Nodelist")
            .arrayPattern()

            // Relational and equality operators (mapping directly from RFC 9535 filters)
            .functionAlias("eq", "<T>(T, T) -> Bool")
            .functionAlias("neq", "<T>(T, T) -> Bool")
            .functionAlias("gt", "(Number, Number) -> Bool", "(String, String) -> Bool")
            .functionAlias("gte", "(Number, Number) -> Bool", "(String, String) -> Bool")
            .functionAlias("lt", "(Number, Number) -> Bool", "(String, String) -> Bool")
            .functionAlias("lte", "(Number, Number) -> Bool", "(String, String) -> Bool")

            // Logical
            .functionAlias("and", "(Bool, Bool) -> Bool")
            .functionAlias("or", "(Bool, Bool) -> Bool")
            .functionAlias("not", "(Bool) -> Bool")

            .build();
}
