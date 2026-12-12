package dev.akre.covenant.types;

import java.util.*;

/**
 * The base interface for all types in the Covenant type system.
 */
public sealed interface TypeDef
        permits ApplicableDef, ValueConstraint, ContainerDef, GenericTypeDef, NominalDef, SymbolType {

    default EnumSet<dev.akre.covenant.api.TypeAttribute> attributes() {
        return EnumSet.noneOf(dev.akre.covenant.api.TypeAttribute.class);
    }

    String repr();

    boolean satisfiesOther(TypeEngine system, TypeDef other);

    Collection<TypeDef> prune(TypeEngine system, TypeDef typeDef);

    Collection<TypeDef> graft(TypeEngine system, TypeDef typeDef);

    Collection<TypeDef> invert(TypeEngine system);
}
