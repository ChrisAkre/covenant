package dev.akre.covenant.types;

import dev.akre.covenant.api.TypeSystem;

/**
 * Legacy compatibility wrapper extending {@link dev.akre.covenant.api.JsonSchemaParser}.
 */
public class JsonSchemaParser extends dev.akre.covenant.api.JsonSchemaParser {

    public JsonSchemaParser(TypeSystem system) {
        super(system);
    }
}
