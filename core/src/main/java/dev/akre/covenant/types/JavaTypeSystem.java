package dev.akre.covenant.types;

import dev.akre.covenant.api.Type;
import dev.akre.covenant.api.TypeValidationException;
import java.util.Map.Entry;

/**
 * A predefined type system containing standard Java types and constructors.
 */
public final class JavaTypeSystem {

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
            .typeAlias("java.lang.Object", "Object")
            .build();

    /**
     * Contract verification: Checks if the target system supports all standard Java types required by the parser.
     */
    public static void checkContract(TypeEngine other) {
        if (other == INSTANCE) {
            return;
        }

        for (Entry<String, TypeDef> entry : INSTANCE.typeDefs().entrySet()) {
            String name = entry.getKey();
            TypeDef refDef = entry.getValue();
            TypeDef otherDef = other.findDef(name)
                    .orElseThrow(() ->
                            new TypeValidationException("TypeEngine is missing required Java type: " + name));

            // Atom/Template Hierarchy check
            if (refDef instanceof AtomType refAtom) {
                for (String pName : refAtom.parentNames()) {
                    TypeDef otherParent = other.findDef(pName)
                            .orElseThrow(() -> new TypeValidationException(
                                    "TypeEngine is missing required Java type: " + pName));
                    if (!other.isAssignableDef(otherDef, otherParent)) {
                        throw new TypeValidationException(
                                "Atom '%s' in target system must satisfy '%s' to be Java-compatible"
                                        .formatted(name, pName));
                    }
                }
            } else if (refDef instanceof TemplateType refTemplate) {
                for (String pName : refTemplate.parentNames()) {
                    TypeDef otherParent = other.findDef(pName)
                            .orElseThrow(() -> new TypeValidationException(
                                    "TypeEngine is missing required Java type: " + pName));
                    if (!other.isAssignableDef(otherDef, otherParent)) {
                        throw new TypeValidationException(
                                "Template '%s' in target system must satisfy '%s' to be Java-compatible"
                                        .formatted(name, pName));
                    }
                }
                // Check constructor presence
                if (refTemplate.constructor() != null
                        && (!(otherDef instanceof TemplateType t) || t.constructor() == null)) {
                    throw new TypeValidationException("Template '%s' must have a TypeConstructor".formatted(name));
                }
            } else {
                // Logic for aliases/functions (Semantic round-trip)
                TypeDef requiredSpec = other.parseDef(refDef.repr());
                if (!other.isSubtypeOf(otherDef, requiredSpec)) {
                    throw new TypeValidationException(
                            "Type '%s' is incompatible with JavaTypeSystem. Expected at least: %s, Found: %s"
                                    .formatted(name, requiredSpec.repr(), otherDef.repr()));
                }
            }
        }
    }
}
