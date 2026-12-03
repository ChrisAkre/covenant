package dev.akre.covenant.types;

import static org.junit.jupiter.api.Assertions.*;

import dev.akre.covenant.api.BoundOp;
import dev.akre.covenant.api.JsonSchemaParser;
import dev.akre.covenant.api.PropertyPresence;
import dev.akre.covenant.api.Type;
import dev.akre.covenant.api.TypeParseException;
import dev.akre.covenant.api.TypeParameter;
import dev.akre.covenant.api.TypeSession;
import dev.akre.covenant.api.TypeSystem;
import dev.akre.covenant.api.TypeSystemException;
import dev.akre.covenant.api.TypeSystems;
import dev.akre.covenant.api.TypeValidationException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;

public class ApiSmokeTest {

    @Test
    public void testApiInterfaces() {
        TypeSystem ts = TypeSystems.json();

        // Test Template lookup
        Type.TemplateType arrayTemplate = ts.template("Array");
        assertNotNull(arrayTemplate);
        assertEquals("Array", arrayTemplate.repr());
        assertTrue(arrayTemplate.asTemplate().isPresent());
        assertFalse(arrayTemplate.asGeneric().isPresent());

        // Test Construction via API
        Type intType = ts.type("Int");
        assertFalse(intType instanceof Type.GenericType);
        assertFalse(intType.asGeneric().isPresent());
        assertFalse(intType.asObject().isPresent());
        assertFalse(intType.asArray().isPresent());
        assertFalse(intType.asFunction().isPresent());
        assertFalse(intType.asTemplate().isPresent());

        Type.GenericType intArray =
                arrayTemplate.construct(List.of(new TypeParameter.Positional(intType, 0, false)));

        assertNotNull(intArray);
        assertTrue(intArray.isArray());
        assertFalse(intArray.isObject());
        assertTrue(intArray.asArray().isPresent());
        assertFalse(intArray.asObject().isPresent());
        assertEquals("Array<Int>", intArray.repr());

        // Test Generic Parameters retrieval
        List<TypeParameter> params = intArray.genericParameters();
        assertEquals(1, params.size());
        assertTrue(params.get(0) instanceof TypeParameter.Positional);
        TypeParameter.Positional p0 = (TypeParameter.Positional) params.get(0);
        assertEquals("Int", params.get(0).type().repr());
        assertFalse(p0.variadic());
    }

    @Test
    public void testObjectConstruction() {
        TypeSystem ts = TypeSystems.json();
        Type.TemplateType objectTemplate = ts.template("Object");
        Type stringType = ts.type("String");
        Type intType = ts.type("Int");

        Type.GenericType personType = objectTemplate.construct(List.of(
                new TypeParameter.Named(stringType, "name", false),
                new TypeParameter.Named(intType, "age", false)));

        assertNotNull(personType);
        assertTrue(personType.isObject());
        assertFalse(personType.isArray());
        assertTrue(personType.asObject().isPresent());
        assertFalse(personType.asArray().isPresent());
        assertTrue(personType.repr().contains("name: String"));
        assertTrue(personType.repr().contains("age: Int"));

        List<TypeParameter> params = personType.genericParameters();
        assertEquals(2, params.size());

        TypeParameter pName = params.stream()
                .filter(p ->
                        p instanceof TypeParameter.Named n && n.name().equals("name"))
                .findFirst()
                .orElseThrow();
        assertEquals("String", pName.type().repr());
    }

    @Test
    public void testSetOperations() {
        TypeSystem ts = TypeSystems.json();
        Type stringType = ts.type("String");
        Type intType = ts.type("Int");
        Type nullType = ts.type("Null");

        // Union
        Type stringOrInt = stringType.union(intType);
        assertEquals("Int | String", stringOrInt.repr());
        assertEquals(2, stringOrInt.unionBranches().size());

        // Intersect
        Type empty = stringType.intersect(intType);
        assertEquals("bottom", empty.repr());
        assertTrue(empty.isBottom());
        assertTrue(empty.unionBranches().isEmpty());

        // Negate
        Type notNull = nullType.negate();
        assertEquals("~Null", notNull.repr());

        // Complex: Int and String are both disjoint from Null, so ~Null simplifies away
        Type complex = stringType.union(intType).intersect(notNull);
        assertEquals("Int | String", complex.repr());
    }

    @Test
    public void testServiceLoaderBuildersAndPresets() {
        TypeSystem json = TypeSystems.json();
        TypeSystem java = TypeSystems.java();
        assertNotNull(json.find("Symbol").orElse(null));
        assertNotNull(java.find("java.lang.Object").orElse(null));

        TypeSystem extended = TypeSystems.builder(json)
                .functionAlias("id", "<T>(T) -> T")
                .build();
        Type.TypeFunction idFn = extended.typeFunction("id");
        assertTrue(idFn.asFunction().isPresent());
        assertEquals("Int", idFn.evaluate(extended.type("Int")).repr());

        TypeSystem custom = TypeSystems.builder()
                .atom("Top").asTop()
                .atom("Bot").asBottom()
                .atom("Item").asAbstract().closedDomain("'a'", "'b'")
                .build();
        assertTrue(custom.type("Top").isTop());
        assertTrue(custom.type("Bot").isBottom());
        assertTrue(custom.type("Item").isAbstract());
        assertTrue(custom.type("Item").isSubtypeOf(custom.symbol("a").union(custom.symbol("b"))));
    }

    @Test
    public void testSemanticPredicatesAndSubInterfaceIsolation() {
        TypeSystem ts = TypeSystems.json();
        Type intType = ts.type("Int");
        Type numType = ts.type("Number");
        Type strType = ts.type("String");
        Type bottom = ts.bottom();

        assertTrue(intType.isInteger());
        assertTrue(intType.isSubtypeOf(numType));
        assertTrue(numType.isSupertypeOf(intType));
        assertTrue(bottom.isSubtypeOf(strType));
        assertFalse(strType.isAssignableFrom(bottom));
        assertTrue(intType.isDisjointFrom(strType));
        assertFalse(intType.isDisjointFrom(numType));
        assertTrue(intType.isEquivalentTo(ts.type("Int")));
        assertTrue(bottom.isEquivalentTo(ts.bottom()));
    }

    @Test
    public void testProgrammaticFactoriesAndBulkCombinators() {
        TypeSystem ts = TypeSystems.json();

        Type strLit = ts.literal("fiction");
        assertTrue(strLit.isEquivalentTo(ts.expression("String & \"fiction\"")));
        assertTrue(strLit.isString());
        assertEquals("fiction", strLit.literalValue().orElseThrow());

        Type intLit = ts.literal(42L);
        assertTrue(intLit.isEquivalentTo(ts.expression("Int & eq 42")));
        assertTrue(intLit.isInteger());
        assertEquals("42", intLit.literalValue().orElseThrow());

        Type dblLit = ts.literal(3.5);
        assertTrue(dblLit.isEquivalentTo(ts.expression("Float & eq 3.5")));

        Type decLit = ts.literal(new BigDecimal("10"));
        assertTrue(decLit.isEquivalentTo(ts.expression("Number & eq 10")));

        Type boolLit = ts.literal(true);
        assertTrue(boolLit.isEquivalentTo(ts.expression("true")));
        assertEquals("true", boolLit.literalValue().orElseThrow());

        Type symLit = ts.symbol("USD");
        assertTrue(symLit.isEquivalentTo(ts.expression("'USD'")));
        assertEquals("USD", symLit.literalValue().orElseThrow());

        Type boundedNum = ts.type("Number").intersect(ts.numericBound(BoundOp.GT, 10));
        assertTrue(boundedNum.isEquivalentTo(ts.expression("Number & gt 10")));

        Type boundedStr = ts.type("String").intersect(ts.stringBound(BoundOp.LT, "m"));
        assertTrue(boundedStr.isEquivalentTo(ts.expression("String & lt \"m\"")));

        Type boolEqFalse = ts.type("Bool").intersect(ts.booleanBound(BoundOp.EQ, false));
        assertTrue(boolEqFalse.isEquivalentTo(ts.literal(false)));

        Type regex = ts.type("String").intersect(ts.matching("^foo"));
        assertEquals("^foo", regex.regexPattern().orElseThrow());
        assertTrue(regex.isDisjointFrom(ts.literal("bar")));
        assertFalse(ts.type("String").intersect(ts.notMatching("^foo")).isDisjointFrom(ts.literal("bar")));

        Type shortStr = ts.type("String").intersect(ts.lengthBetween(2, 5));
        assertTrue(shortStr.isEquivalentTo(ts.expression("String & minlength 2 & maxlength 5")));

        Type emptyIntersection = ts.intersectAll(List.of());
        assertTrue(emptyIntersection.isTop());
        Type emptyUnion = ts.unionAll(List.of());
        assertTrue(emptyUnion.isBottom());

        TypeParameter varPos = TypeParameter.at(0, ts.type("Int"), true);
        assertTrue(((TypeParameter.Positional) varPos).variadic());
        Type.GenericType varArray = ts.template("Array").construct(List.of(varPos));
        assertTrue(varArray.isEquivalentTo(ts.array(ts.type("Int"))));
    }

    @Test
    public void testStructuralDecompositionViewsAndSession() throws Exception {
        TypeSystem ts = TypeSystems.json();

        Type obj = ts.object(
                TypeParameter.named("id", ts.type("Int")),
                TypeParameter.named("opt?", ts.type("String")),
                TypeParameter.spread(ts.type("Bool")));
        Type.ObjectView objView = obj.asObject().orElseThrow();
        assertTrue(objView.isOpen());
        assertEquals(PropertyPresence.REQUIRED, obj.propertyPresence("id"));
        assertEquals(PropertyPresence.OPTIONAL, obj.propertyPresence("opt"));
        assertEquals(PropertyPresence.OPTIONAL, obj.propertyPresence("extra"));
        assertTrue(obj.property("id").isEquivalentTo(ts.type("Int")));
        assertTrue(obj.property("extra").isEquivalentTo(ts.type("Bool")));

        Type closed = obj.close();
        assertFalse(closed.asObject().orElseThrow().isOpen());
        assertEquals(PropertyPresence.ABSENT, closed.propertyPresence("extra"));
        assertTrue(closed.property("extra").isBottom());

        Type tuple = ts.tuple(ts.type("Int"), ts.type("String"), ts.type("Bool"));
        Type.ArrayView arrView = tuple.asArray().orElseThrow();
        assertTrue(arrView.isFixedLength());
        assertEquals(3, arrView.prefixElements().size());
        assertTrue(tuple.elementAt(0).isEquivalentTo(ts.type("Int")));
        assertTrue(tuple.elementAt(-1).isEquivalentTo(ts.type("Bool")));
        assertTrue(tuple.slice(0L, 2L, 1L).isEquivalentTo(ts.expression("Int | String")));
        assertTrue(tuple.descendants().isAssignableFrom(ts.type("Bool")));

        // JSON schema parser in covenant-api
        JsonSchemaParser schemaParser = new JsonSchemaParser(ts);
        Type parsed = schemaParser.parse(new ObjectMapper().readTree("{\"type\": \"string\", \"minLength\": 3}"));
        assertTrue(parsed.isEquivalentTo(ts.expression("String & minlength 3")));
        assertThrows(TypeValidationException.class, () -> new JsonSchemaParser(TypeSystems.builder().atom("Only").build()));
        assertThrows(TypeParseException.class, () -> ts.expression("String &"));

        // Scoped TypeSession lifecycle
        Type sessionLit;
        TypeSession session = ts.newSession();
        try (session) {
            sessionLit = session.literal("hello");
            assertTrue(session.intersect(obj.property("opt"), sessionLit).isEquivalentTo(sessionLit));
        }
        assertEquals("\"hello\"", sessionLit.repr());
        assertThrows(TypeSystemException.class, () -> session.literal("world"));
    }
}
