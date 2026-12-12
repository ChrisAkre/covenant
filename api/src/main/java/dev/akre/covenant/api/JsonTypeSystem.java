package dev.akre.covenant.api;

import tools.jackson.databind.JsonNode;

/**
 * A predefined {@link TypeSystem} containing standard JSON types and constructors,
 * constructed on top of the {@link TypeSystems} SPI.
 */
public final class JsonTypeSystem {

    public static final TypeSystem INSTANCE = TypeSystems.builder()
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
            .satisfies("Number", "Float")
            .atom("Array")
            .arrayPattern()
            .atom("Object")
            .objectPattern()
            .build();

    private JsonTypeSystem() {}

    /**
     * Parses a Jackson 3 {@link JsonNode} schema into a {@link Type} using {@link #INSTANCE}.
     */
    public static Type fromSchema(JsonNode schema) {
        return new JsonSchemaParser(INSTANCE).parse(schema);
    }

    /**
     * Verifies that {@code system} satisfies the JSON type contract required by {@link JsonSchemaParser}.
     */
    public static void checkContract(TypeSystem system) {
        JsonSchemaParser.checkContract(system);
    }
}
