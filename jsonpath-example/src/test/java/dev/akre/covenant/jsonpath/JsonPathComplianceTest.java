package dev.akre.covenant.jsonpath;

import dev.akre.covenant.api.Type;
import dev.akre.covenant.api.TypeParameter;
import dev.akre.covenant.types.AbstractTypeSystem;
import dev.akre.covenant.types.BooleanConstraint;
import dev.akre.covenant.types.GenericTypeDef;
import dev.akre.covenant.types.NumberConstraint;
import dev.akre.covenant.types.OwnedTypeDef;
import dev.akre.covenant.types.StringConstraint;
import dev.akre.covenant.types.TypeDef;
import dev.akre.covenant.types.TypeDefParam;
import dev.akre.covenant.types.ValueConstraint;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Type-checking test harness running the entire official RFC 9535 JSONPath Compliance Test Suite (CTS).
 * <ul>
 *     <li>For every {@code invalid_selector: true} case (263 cases), verifies that {@link JsonPathCovenantChecker}
 *     statically rejects the query (RFC 9535 grammar, integer range, or function well-typedness violation).</li>
 *     <li>For every valid case (475 cases), derives both an exact literal/tuple Covenant type and a widened
 *     structural schema type from {@code document}, infers the query output type, and verifies soundness:
 *     every runtime output element in {@code result} is assignable to the inferred {@code Nodelist} element type.</li>
 * </ul>
 */
public class JsonPathComplianceTest {

    private static final AbstractTypeSystem SYSTEM = JsonPathTypeSystem.INSTANCE;
    private static final JsonPathCovenantChecker CHECKER = new JsonPathCovenantChecker(true);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static Stream<Arguments> ctsTestCases() throws Exception {
        try (InputStream is = JsonPathComplianceTest.class.getResourceAsStream("/cts/cts.json")) {
            assertNotNull(is, "Missing /cts/cts.json compliance test suite resource");
            JsonNode root = MAPPER.readTree(is);
            JsonNode tests = root.get("tests");
            List<Arguments> args = new ArrayList<>();
            for (JsonNode testNode : tests) {
                String name = testNode.get("name").asString();
                args.add(Arguments.of(Named.of(name, testNode)));
            }
            return args.stream();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("ctsTestCases")
    public void testComplianceCase(JsonNode testNode) {
        String name = testNode.get("name").asString();
        String selector = testNode.get("selector").asString();
        boolean invalidSelector = testNode.has("invalid_selector") && testNode.get("invalid_selector").asBoolean();

        if (invalidSelector) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> CHECKER.parseAndValidate(selector),
                    () -> "Expected invalid selector to be rejected [" + name + "]: " + selector);
            return;
        }

        // Valid RFC 9535 selector: must parse and statically validate
        assertDoesNotThrow(
                () -> CHECKER.parseAndValidate(selector),
                () -> "Expected valid selector to parse and validate [" + name + "]: " + selector);

        JsonNode document = testNode.get("document");
        JsonNode expectedResult = testNode.has("result")
                ? testNode.get("result")
                : testNode.get("results").get(0);

        // Verify soundness against BOTH exact (literal/tuple) and widened (structural) schemas derived from document
        verifySoundness(name, selector, document, expectedResult, true);
        verifySoundness(name, selector, document, expectedResult, false);
    }

    private void verifySoundness(
            String name, String selector, JsonNode document, JsonNode expectedResult, boolean exact) {
        Type inputSchema = jsonNodeToType(document, exact);
        Type inferred = CHECKER.infer(inputSchema, selector);
        Type inferredElement = extractNodelistElementType(inferred);

        if (expectedResult.isEmpty()) {
            assertNotNull(inferred, "Inferred type should not be null [" + name + "]");
            return;
        }

        assertFalse(
                inferredElement.isBottom(),
                () -> "Soundness violation (" + (exact ? "exact" : "widened") + "): inferred bottom for non-empty result"
                        + " [" + name + "] selector=" + selector
                        + " input=" + inputSchema.repr()
                        + " expectedResult=" + expectedResult);

        for (int i = 0; i < expectedResult.size(); i++) {
            JsonNode actualValue = expectedResult.get(i);
            Type actualType = jsonNodeToType(actualValue, true);
            int idx = i;
            assertTrue(
                    inferredElement.isAssignableFrom(actualType),
                    () -> "Soundness violation (" + (exact ? "exact" : "widened") + ") at result[" + idx + "]"
                            + " [" + name + "] selector=" + selector
                            + "\n  Input schema:    " + inputSchema.repr()
                            + "\n  Inferred elem:   " + inferredElement.repr()
                            + "\n  Actual value:    " + actualValue
                            + "\n  Actual type:     " + actualType.repr());
        }
    }

    private Type extractNodelistElementType(Type inferred) {
        TypeDef raw = ((OwnedTypeDef) inferred).def();
        if (raw instanceof GenericTypeDef gen && gen.template().name().equals("Nodelist")) {
            if (gen.parameters().isEmpty()) {
                return SYSTEM.bottom();
            }
            Type union = SYSTEM.bottom();
            for (TypeDefParam tp : gen.parameters()) {
                Type t = SYSTEM.wrap(tp.type());
                if (!t.isBottom()) {
                    union = union.isBottom() ? t : union.union(t);
                }
            }
            return union;
        }
        return inferred;
    }

    /**
     * Converts a concrete JSON value into a Covenant {@link Type}.
     *
     * @param exact when {@code true}, preserves exact literal value constraints and fixed tuple arrays;
     *              when {@code false}, widens primitives to base types and arrays to variadic element unions.
     */
    private Type jsonNodeToType(JsonNode node, boolean exact) {
        if (node == null || node.isNull()) {
            return SYSTEM.type("Null");
        }
        if (node.isBoolean()) {
            Type base = SYSTEM.type("Bool");
            if (!exact) {
                return base;
            }
            return base.intersect(SYSTEM.wrap(new BooleanConstraint(ValueConstraint.Operator.EQ, node.asBoolean())));
        }
        if (node.isIntegralNumber()) {
            Type base = SYSTEM.type("Int");
            if (!exact) {
                return base;
            }
            return base.intersect(SYSTEM.wrap(new NumberConstraint(ValueConstraint.Operator.EQ, node.decimalValue())));
        }
        if (node.isFloatingPointNumber() || node.isNumber()) {
            Type base = SYSTEM.type("Float");
            if (!exact) {
                return base;
            }
            BigDecimal dec = node.decimalValue();
            return base.intersect(SYSTEM.wrap(new NumberConstraint(ValueConstraint.Operator.EQ, dec)));
        }
        if (node.isString()) {
            Type base = SYSTEM.type("String");
            if (!exact) {
                return base;
            }
            return base.intersect(SYSTEM.wrap(new StringConstraint(ValueConstraint.Operator.EQ, node.asString())));
        }
        if (node.isArray()) {
            if (node.isEmpty()) {
                return SYSTEM.template("Array").construct(List.of());
            }
            if (exact) {
                List<TypeParameter> params = new ArrayList<>(node.size());
                for (int i = 0; i < node.size(); i++) {
                    params.add(new TypeParameter.Positional(jsonNodeToType(node.get(i), true), i, false));
                }
                return SYSTEM.template("Array").construct(params);
            } else {
                Type elemUnion = SYSTEM.bottom();
                for (JsonNode elem : node) {
                    Type elemType = jsonNodeToType(elem, false);
                    elemUnion = elemUnion.isBottom() ? elemType : elemUnion.union(elemType);
                }
                return SYSTEM.template("Array").construct(List.of(new TypeParameter.Positional(elemUnion, 0, true)));
            }
        }
        if (node.isObject()) {
            List<TypeParameter> params = new ArrayList<>();
            for (Map.Entry<String, JsonNode> entry : node.properties()) {
                params.add(new TypeParameter.Named(jsonNodeToType(entry.getValue(), exact), entry.getKey(), false));
            }
            return SYSTEM.template("Object").construct(params);
        }
        return SYSTEM.top();
    }
}
