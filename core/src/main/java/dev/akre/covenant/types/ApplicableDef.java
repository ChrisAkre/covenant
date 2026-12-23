package dev.akre.covenant.types;

import java.util.List;

public sealed interface ApplicableDef extends TypeDef permits FunctionType, FunctionType.Signature {
    record OverloadDef(TypeDef returnType, List<TypeDef> parameters) {}

    TypeDef evaluate(TypeEngine system, List<TypeDef> args);

    List<OverloadDef> overloads(TypeEngine system, List<TypeDef> args);
}
