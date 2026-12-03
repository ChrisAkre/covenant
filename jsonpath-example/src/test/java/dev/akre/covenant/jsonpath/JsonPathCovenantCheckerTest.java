package dev.akre.covenant.jsonpath;

import dev.akre.covenant.api.Type;
import dev.akre.covenant.types.AbstractTypeSystem;
import dev.akre.covenant.types.JsonSchemaParser;
import dev.akre.covenant.types.JsonTypeSystem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertTrue;

public class JsonPathCovenantCheckerTest {

    private JsonPathCovenantChecker checker;
    private AbstractTypeSystem system;
    private ObjectMapper mapper;
    private JsonSchemaParser jsonParser;

    private static final String STORE_SCHEMA = """
    {
      "type": "object",
      "properties": {
        "store": {
          "type": "object",
          "properties": {
            "book": {
              "type": "array",
              "items": {
                "type": "object",
                "properties": {
                  "category": { "type": "string" },
                  "author": { "type": "string" },
                  "title": { "type": "string" },
                  "isbn": { "type": "string" },
                  "price": { "type": "number" }
                },
                "required": ["category", "author", "title", "price"],
                "additionalProperties": false
              }
            },
            "bicycle": {
              "type": "object",
              "properties": {
                "color": { "type": "string" },
                "price": { "type": "number" }
              },
              "required": ["color", "price"],
              "additionalProperties": false
            }
          },
          "required": ["book", "bicycle"],
          "additionalProperties": false
        },
        "expensive": {
          "type": "number"
        }
      },
      "required": ["store", "expensive"],
      "additionalProperties": false
    }
    """;

    @BeforeEach
    public void setup() {
        checker = new JsonPathCovenantChecker(false);
        system = JsonPathTypeSystem.INSTANCE;
        mapper = new ObjectMapper();
        jsonParser = new JsonSchemaParser(system);
    }

    private Type parseSchema(String jsonSchema) throws Exception {
        return jsonParser.parse(mapper.readTree(jsonSchema));
    }

    @Test
    public void testWildcardAndUnions() throws Exception {
        Type schema = parseSchema(STORE_SCHEMA);
        Type expected = system.expression("Nodelist<Number>");

        Type inferred = checker.infer(schema, "$.store.*.price");
        assertTrue(expected.isAssignableFrom(inferred), "Wildcard extraction should result in Nodelist<Number>. Expected: " + expected.repr() + ", Actual: " + inferred.repr());
    }

    @Test
    public void testMathematicalFilters() throws Exception {
        Type schema = parseSchema(STORE_SCHEMA);
        Type inferred = checker.infer(schema, "$.store.book[?(@.category == 'fiction')]");

        // Since `additionalProperties: false` was set, there is no spread.
        // The original type is: Object<category: String, author: String, title: String, isbn: ?String, price: Number>
        // The constraint applied is: Object<category: 'fiction' & String, ...>
        // The result type generated during traversal might collapse into generic constraints
        Type expected = system.expression("Nodelist<Object<category: \"fiction\", ...>>");

        assertTrue(expected.isAssignableFrom(inferred), "Filter should narrow member type appropriately. Expected: " + expected.repr() + ", Actual: " + inferred.repr());

        // Ensure price property is preserved after narrowing
        Type priceConstraint = system.expression("Nodelist<Object<price: Number, ...>>");
        assertTrue(priceConstraint.isAssignableFrom(inferred), "Narrowed object should retain price: Number. Actual: " + inferred.repr());
    }

    @Test
    public void testDeepScan() throws Exception {
        Type schema = parseSchema(STORE_SCHEMA);
        Type inferred = checker.infer(schema, "$..price");

        // Deep scan for 'price' should extract Number from book properties, and Number from bicycle properties.
        // Thus the resulting type is Nodelist<Number>
        Type expectedPriceResult = system.expression("Nodelist<Number>");
        assertTrue(expectedPriceResult.isAssignableFrom(inferred), "Deep scan should union all 'price' properties. Expected: " + expectedPriceResult.repr() + ", Actual: " + inferred.repr());
    }

    @Test
    public void testDefinitePathNoWrapper() throws Exception {
        String jsonSchema = """
        {
          "type": "object",
          "properties": {
            "name": { "type": "string" }
          },
          "additionalProperties": false
        }
        """;
        Type schema = parseSchema(jsonSchema);
        Type inferred = checker.infer(schema, "$.name");

        Type expected = system.expression("String");
        assertTrue(expected.isAssignableFrom(inferred), "Definite path without option enabled should not wrap in Nodelist");
    }

    @Test
    public void testDefinitePathWithWrapper() throws Exception {
        JsonPathCovenantChecker configuredChecker = new JsonPathCovenantChecker(true);
        String jsonSchema = """
        {
          "type": "object",
          "properties": {
            "name": { "type": "string" }
          },
          "additionalProperties": false
        }
        """;
        Type schema = parseSchema(jsonSchema);
        Type inferred = configuredChecker.infer(schema, "$.name");

        Type expected = system.expression("Nodelist<String>");
        assertTrue(expected.isAssignableFrom(inferred), "Definite path with option enabled should wrap in Nodelist");
    }

    @Test
    public void testCompoundLogicalAndExistenceFilters() throws Exception {
        Type schema = parseSchema(STORE_SCHEMA);

        // Compound AND filter narrows both category and price
        Type andInferred = checker.infer(schema, "$.store.book[?@.category == 'fiction' && @.price < 10]");
        Type andExpected = system.expression("Nodelist<Object<category: \"fiction\", price: Number & lt 10, ...>>");
        assertTrue(andExpected.isAssignableFrom(andInferred), "Expected: " + andExpected.repr() + ", Actual: " + andInferred.repr());

        // Compound OR filter yields union of narrowed branches
        Type orInferred = checker.infer(schema, "$.store.book[?@.category == 'fiction' || @.category == 'reference']");
        Type orExpected = system.expression("Nodelist<Object<category: \"fiction\", ...> | Object<category: \"reference\", ...>>");
        assertTrue(orExpected.isAssignableFrom(orInferred), "Expected: " + orExpected.repr() + ", Actual: " + orInferred.repr());

        // Existence filter on union array eliminates non-matching branch
        Type unionArray = system.expression("Array<Object<a: Int>, Object<b: String>>");
        Type existsA = checker.infer(unionArray, "$[?@.a]");
        Type expectedA = system.expression("Nodelist<Object<a: Int>>");
        assertTrue(expectedA.isAssignableFrom(existsA), "Expected: " + expectedA.repr() + ", Actual: " + existsA.repr());

        Type notExistsA = checker.infer(unionArray, "$[?!@.a]");
        Type expectedB = system.expression("Nodelist<Object<b: String>>");
        assertTrue(expectedB.isAssignableFrom(notExistsA), "Expected: " + expectedB.repr() + ", Actual: " + notExistsA.repr());
    }

    @Test
    public void testTupleIndexingSlicingAndFunctions() throws Exception {
        // Exact tuple indexing (positive & negative) and slicing
        Type tuple = system.expression("Array<Int, String, Bool>");
        assertTrue(system.expression("Int").isAssignableFrom(checker.infer(tuple, "$[0]")));
        assertTrue(system.expression("String").isAssignableFrom(checker.infer(tuple, "$[1]")));
        assertTrue(system.expression("Bool").isAssignableFrom(checker.infer(tuple, "$[-1]")));
        assertTrue(system.expression("Nodelist<Int | String>").isAssignableFrom(checker.infer(tuple, "$[0:2]")));
        assertTrue(system.expression("Nodelist<Int | Bool>").isAssignableFrom(checker.infer(tuple, "$[0, 2]")));

        // Built-in functions: match() narrows to String, length() narrows with LengthConstraint
        Type mixed = system.expression("Array<Object<val: String>, Object<val: Int>>");
        Type matched = checker.infer(mixed, "$[?match(@.val, 'foo.*')]");
        Type expectedMatched = system.expression("Nodelist<Object<val: String, ...>>");
        assertTrue(expectedMatched.isAssignableFrom(matched), "Expected: " + expectedMatched.repr() + ", Actual: " + matched.repr());

        Type strings = system.expression("Array<String...>");
        Type longStrings = checker.infer(strings, "$[?length(@) >= 3]");
        Type expectedLong = system.expression("Nodelist<String & minlength 3>");
        assertTrue(expectedLong.isAssignableFrom(longStrings), "Expected: " + expectedLong.repr() + ", Actual: " + longStrings.repr());
    }
}
