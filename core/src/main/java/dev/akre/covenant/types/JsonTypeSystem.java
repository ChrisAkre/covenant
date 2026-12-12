package dev.akre.covenant.types;

import dev.akre.covenant.api.Type;

/**
 * A predefined type system containing standard JSON types and constructors.
 */
public final class JsonTypeSystem {

    public static final TypeEngine INSTANCE = new TypeSystemBuilderImpl()
            .atom("top")
            .asTop()
            .atom("bottom")
            .asBottom()
            .atom("Null")
            .asNull()
            .typeAlias("Any", "top")
            .atom("Bool")
            .asBoolean()
            .atom("String")
            .supportsTextualBounds()
            .atom("Symbol")
            .atom("Number")
            .supportsNumericBounds()
            .atom("Float")
            .satisfies("Number")
            .atom("Int")
            .asInteger()
            .satisfies("Number")
            .satisfies("Float")
            .atom("Array")
            .arrayPattern()
            .atom("Object")
            .objectPattern()
            .build();

    /**
     * Parses a Jackson 3 JsonNode schema into a TypeDef using the default JsonTypeSystem.
     */
    public static Type fromSchema(tools.jackson.databind.JsonNode schema) {
        return new JsonSchemaParser(INSTANCE).parse(schema);
    }

    /**
     * Contract verification: Checks if the target system supports all standard JSON atoms and aliases.
     */
    public static void checkContract(TypeEngine other) {
        if (other == INSTANCE) {
            return;
        }
        dev.akre.covenant.api.JsonSchemaParser.checkContract(other);
    }
}
