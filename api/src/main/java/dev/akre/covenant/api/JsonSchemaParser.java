package dev.akre.covenant.api;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Parser that translates a Jackson 3 {@link JsonNode} (JSON Schema) into a Covenant {@link Type}
 * using solely the {@link dev.akre.covenant.api} surface.
 */
public class JsonSchemaParser {

    private static final List<String> REQUIRED_JSON_TYPES = List.of(
            "top", "bottom", "Null", "Any", "Bool", "String", "Symbol",
            "Number", "Float", "Int", "Array", "Object");

    private final TypeSystem system;

    public JsonSchemaParser() {
        this(TypeSystems.json());
    }

    public JsonSchemaParser(TypeSystem system) {
        Objects.requireNonNull(system, "TypeSystem must not be null");
        checkContract(system);
        this.system = system;
    }

    /**
     * Validates that {@code system} defines all standard JSON atoms, templates, attributes, and
     * subtyping relationships required by {@link JsonSchemaParser}.
     *
     * @throws TypeValidationException if any required JSON type or hierarchy rule is missing.
     */
    public static void checkContract(TypeSystem system) {
        for (String name : REQUIRED_JSON_TYPES) {
            if (system.find(name).isEmpty()) {
                throw new TypeValidationException("TypeSystem is missing required JSON type: " + name);
            }
        }

        Type top = system.type("top");
        Type bottom = system.type("bottom");
        Type nil = system.type("Null");
        Type any = system.type("Any");
        Type bool = system.type("Bool");
        Type str = system.type("String");
        Type num = system.type("Number");
        Type flt = system.type("Float");
        Type integer = system.type("Int");

        if (!top.isTop() || !bottom.isBottom() || !nil.isNull()
                || !bool.isBoolean() || !str.isString() || !num.isNumeric() || !integer.isInteger()) {
            throw new TypeValidationException("TypeSystem JSON core atoms lack required semantic attributes");
        }
        if (!top.isAssignableFrom(any) || !any.isAssignableFrom(top)) {
            throw new TypeValidationException("Type 'Any' is incompatible with JSON top type");
        }
        if (!flt.isAssignableTo(num)) {
            throw new TypeValidationException("Atom 'Float' in target system must satisfy 'Number' to be JSON-compatible");
        }
        if (!integer.isAssignableTo(flt) || !integer.isAssignableTo(num)) {
            throw new TypeValidationException("Atom 'Int' in target system must satisfy 'Float' and 'Number' to be JSON-compatible");
        }

        try {
            system.template("Array");
            system.template("Object");
        } catch (RuntimeException e) {
            throw new TypeValidationException("Templates 'Array' and 'Object' must be registered", e);
        }
    }

    public Type parse(JsonNode schema) {
        if (schema.isString()) {
            return system.expression(schema.asString());
        }

        if (schema.has("type")) {
            JsonNode typeNode = schema.get("type");
            if (typeNode.isString()) {
                String typeName = typeNode.asString();
                return switch (typeName) {
                    case "string" -> {
                        Type type = system.type("String");
                        if (schema.has("pattern")) {
                            type = system.intersect(type, system.matching(schema.get("pattern").asString()));
                        }
                        if (schema.has("minLength")) {
                            type = system.intersect(type, system.minLength(schema.get("minLength").asInt()));
                        }
                        if (schema.has("maxLength")) {
                            type = system.intersect(type, system.maxLength(schema.get("maxLength").asInt()));
                        }
                        yield type;
                    }
                    case "number" -> system.type("Number");
                    case "integer" -> system.type("Int");
                    case "boolean" -> system.type("Bool");
                    case "null" -> system.type("Null");
                    case "array" -> parseArray(schema);
                    case "object" -> parseObject(schema);
                    default -> system.find(typeName).orElseThrow();
                };
            }
        }

        if (schema.has("enum")) {
            List<Type> members = new ArrayList<>();
            for (JsonNode member : schema.get("enum")) {
                if (member.isString()) {
                    members.add(system.literal(member.asString()));
                } else if (member.isNumber()) {
                    members.add(system.intersect(
                            system.type("Number"),
                            system.numericBound(BoundOp.EQ, member.decimalValue())));
                } else if (member.isBoolean()) {
                    members.add(system.literal(member.asBoolean()));
                }
            }
            return system.unionAll(members);
        }

        if (schema.has("anyOf")) {
            return system.union(schema.get("anyOf").valueStream().map(this::parse).toArray(Type[]::new));
        }

        if (schema.has("allOf")) {
            return system.intersect(schema.get("allOf").valueStream().map(this::parse).toArray(Type[]::new));
        }

        if (schema.has("oneOf")) {
            return system.union(schema.get("oneOf").valueStream().map(this::parse).toArray(Type[]::new));
        }

        if (schema.has("not")) {
            return parse(schema.get("not")).negate();
        }

        return system.top();
    }

    private Type parseArray(JsonNode schema) {
        List<TypeParameter> params = new ArrayList<>();
        JsonNode items = schema.get("items");
        JsonNode prefixItems = schema.get("prefixItems");

        if (prefixItems != null && prefixItems.isArray()) {
            int i = 0;
            for (JsonNode item : prefixItems) {
                params.add(new TypeParameter.Positional(parse(item), i++, false));
            }
            if (items != null) {
                params.add(new TypeParameter.Positional(parse(items), i, true));
            }
        } else if (items != null && items.isArray()) {
            int i = 0;
            for (JsonNode item : items) {
                params.add(new TypeParameter.Positional(parse(item), i++, false));
            }
            JsonNode additionalItems = schema.get("additionalItems");
            if (additionalItems != null) {
                params.add(new TypeParameter.Positional(parse(additionalItems), i, true));
            }
        } else {
            Type itemsType = items != null ? parse(items) : system.top();
            params.add(new TypeParameter.Positional(itemsType, 0, true));
        }

        Type arrayType = system.template("Array").construct(params);
        if (schema.has("minItems")) {
            arrayType = system.intersect(arrayType, system.minLength(schema.get("minItems").asInt()));
        }
        if (schema.has("maxItems")) {
            arrayType = system.intersect(arrayType, system.maxLength(schema.get("maxItems").asInt()));
        }

        return arrayType;
    }

    private Type parseObject(JsonNode schema) {
        List<TypeParameter> params = new ArrayList<>();
        Set<String> required = new HashSet<>();
        if (schema.has("required")) {
            for (JsonNode req : schema.get("required")) {
                required.add(req.asString());
            }
        }

        if (schema.has("properties")) {
            JsonNode props = schema.get("properties");
            for (Map.Entry<String, JsonNode> entry : props.properties()) {
                String name = entry.getKey();
                params.add(new TypeParameter.Named(parse(entry.getValue()), name, !required.contains(name)));
            }
        }

        if (schema.has("patternProperties")) {
            JsonNode patternProps = schema.get("patternProperties");
            for (Map.Entry<String, JsonNode> entry : patternProps.properties()) {
                String pattern = entry.getKey();
                params.add(new TypeParameter.Constrained(
                        parse(entry.getValue()),
                        "matches",
                        "\"" + pattern.replace("\"", "\"\"") + "\"",
                        true));
            }
        }

        if (schema.has("additionalProperties")) {
            JsonNode addProps = schema.get("additionalProperties");
            if (addProps.isBoolean()) {
                if (addProps.asBoolean()) {
                    params.add(new TypeParameter.Spread(system.top()));
                }
            } else {
                params.add(new TypeParameter.Spread(parse(addProps)));
            }
        } else {
            params.add(new TypeParameter.Spread(system.top()));
        }

        return system.template("Object").construct(params);
    }
}
