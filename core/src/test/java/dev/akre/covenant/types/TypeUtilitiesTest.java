package dev.akre.covenant.types;

import dev.akre.covenant.test.TestTypeSystem;

import static org.junit.jupiter.api.Assertions.*;

import dev.akre.covenant.api.Type;
import dev.akre.covenant.api.TypeUtilities;
import org.junit.jupiter.api.Test;

public class TypeUtilitiesTest {

    private static final TestTypeSystem SYSTEM = TestTypeSystem.of(JsonTypeSystem.INSTANCE);

    @Test
    public void testConcatIncompatibleTypes() {
        Type arrayType = SYSTEM.expression("Array<Int>");
        Type objectType = SYSTEM.expression("Object<a: Int>");
        Type intType = SYSTEM.type("Int");

        // Array + Object -> bottom
        SYSTEM.assertThat(arrayType).concat(objectType).isBottom();

        // Object + Array -> bottom
        SYSTEM.assertThat(objectType).concat(arrayType).isBottom();

        // Object + Int -> bottom
        SYSTEM.assertThat(objectType).concat(intType).isBottom();

        // Int + Int -> bottom
        SYSTEM.assertThat(intType).concat(intType).isBottom();
    }

    @Test
    public void testConcatArrayTypes() {
        Type arrayInt = SYSTEM.expression("Array<Int>");
        Type arrayString = SYSTEM.expression("Array<String>");
        Type arrayEmpty = SYSTEM.expression("Array<>");
        Type arrayIntVariadic = SYSTEM.expression("Array<Int...>");
        Type arrayBool = SYSTEM.expression("Array<Bool>");

        // Fixed + Fixed
        SYSTEM.assertThat(TypeUtilities.concatGenericTypes(arrayInt, arrayString))
                .equivalentTo("Array<Int, String>");

        // Empty + Fixed
        SYSTEM.assertThat(TypeUtilities.concatGenericTypes(arrayEmpty, arrayInt))
                .equivalentTo("Array<Int>");
        SYSTEM.assertThat(TypeUtilities.concatGenericTypes(arrayInt, arrayEmpty))
                .equivalentTo("Array<Int>");

        // Left Variadic + Fixed
        // Array<Int...> + Array<Bool> -> Array<(Int | Bool)...>
        SYSTEM.assertThat(TypeUtilities.concatGenericTypes(arrayIntVariadic, arrayBool))
                .equivalentTo("Array<(Int | Bool)...>");

        // Fixed + Variadic
        // Array<Int> + Array<Int...> -> Array<Int, Int...>
        SYSTEM.assertThat(TypeUtilities.concatGenericTypes(arrayInt, arrayIntVariadic))
                .equivalentTo("Array<Int, Int...>");

        // Variadic + Variadic
        SYSTEM.assertThat(TypeUtilities.concatGenericTypes(arrayIntVariadic, SYSTEM.expression("Array<String...>")))
                .equivalentTo("Array<(Int | String)...>");
    }

    @Test
    public void testConcatObjectTypes() {
        Type objA = SYSTEM.expression("Object<a: Int>");
        Type objB = SYSTEM.expression("Object<b: String>");
        Type objAOpt = SYSTEM.expression("Object<a?: Int>");
        Type objANew = SYSTEM.expression("Object<a: Float>");
        Type objOpen = SYSTEM.expression("Object<...>");

        // Simple concat
        SYSTEM.assertThat(TypeUtilities.concatGenericTypes(objA, objB))
                .equivalentTo("Object<a: Int, b: String>");

        // Overlapping properties (Right overrides Left)
        SYSTEM.assertThat(TypeUtilities.concatGenericTypes(objA, objANew))
                .equivalentTo("Object<a: Float>");

        // Optional property on left, required on right -> required (from right)
        SYSTEM.assertThat(TypeUtilities.concatGenericTypes(objAOpt, objA))
                .equivalentTo("Object<a: Int>");

        // Required property on left, optional on right -> union type and keeps left optionality
        SYSTEM.assertThat(TypeUtilities.concatGenericTypes(objA, objAOpt))
                .equivalentTo("Object<a: Int>");

        // Open objects
        SYSTEM.assertThat(TypeUtilities.concatGenericTypes(objA, objOpen))
                .equivalentTo("Object<...>");

        SYSTEM.assertThat(TypeUtilities.concatGenericTypes(objOpen, objA))
                .equivalentTo("Object<a: Int, ...>");

        // Open object with open object (Any is Top)
        Type objOpenAny = SYSTEM.expression("Object<...>");
        SYSTEM.assertThat(TypeUtilities.concatGenericTypes(objOpenAny, objOpen))
                .equivalentTo("Object<...>");
    }
}
