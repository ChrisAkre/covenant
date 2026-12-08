package dev.akre.covenant.api;

import org.jspecify.annotations.NullMarked;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure-API structural composition utilities for generic array and object types.
 */
@NullMarked
public final class TypeUtilities {

    private record ConstrainedKey(String keyword, String value) {}

    private TypeUtilities() {}

    public static Type concatGenericTypes(Type self, Type other) {
        Objects.requireNonNull(self, "self");
        Objects.requireNonNull(other, "other");
        if (self.isArray() && other.isArray()) {
            return concatArrayTypes(self, other);
        }
        if (self.isObject() && other.isObject()) {
            return concatObjectTypes(self, other);
        }
        return self.system().bottom();
    }

    public static Type concatGenericTypes(Type.GenericType self, Type.GenericType other) {
        return concatGenericTypes((Type) self, (Type) other);
    }

    public static Type concatArrayTypes(Type self, Type other) {
        Objects.requireNonNull(self, "self");
        Objects.requireNonNull(other, "other");
        if (!self.isArray() || !other.isArray()) {
            return self.system().bottom();
        }
        return self.asGeneric()
                .flatMap(left -> other.asGeneric().map(right -> concatArrayTypes(left, right)))
                .orElseGet(() -> self.system().bottom());
    }

    public static Type concatArrayTypes(Type.GenericType self, Type.GenericType other) {
        Objects.requireNonNull(self, "self");
        Objects.requireNonNull(other, "other");
        if (!self.isArray() || !other.isArray()) {
            return self.system().bottom();
        }

        List<TypeParameter> selfParams = self.genericParameters();
        List<TypeParameter> mergedParams = new ArrayList<>();
        int variadicIndex = findFirstVariadicIndex(selfParams);

        if (variadicIndex < 0) {
            // Case A: Left side has fixed length
            for (TypeParameter param : selfParams) {
                if (param instanceof TypeParameter.Positional) {
                    mergedParams.add(param);
                }
            }
            for (TypeParameter param : other.genericParameters()) {
                if (param instanceof TypeParameter.Positional) {
                    mergedParams.add(param);
                }
            }
        } else {
            // Case B: Left side is variadic; absorb trailing left elements and all right elements
            for (int i = 0; i < variadicIndex; i++) {
                TypeParameter param = selfParams.get(i);
                if (param instanceof TypeParameter.Positional) {
                    mergedParams.add(param);
                }
            }

            Type mergedVariadicType = selfParams.get(variadicIndex).type();
            for (int i = variadicIndex + 1; i < selfParams.size(); i++) {
                if (selfParams.get(i) instanceof TypeParameter.Positional pos) {
                    mergedVariadicType = mergedVariadicType.union(pos.type());
                }
            }
            for (TypeParameter param : other.genericParameters()) {
                if (param instanceof TypeParameter.Positional pos) {
                    mergedVariadicType = mergedVariadicType.union(pos.type());
                }
            }

            mergedParams.add(new TypeParameter.Positional(mergedVariadicType, 0, true));
        }

        return self.template().construct(mergedParams);
    }

    public static Type concatObjectTypes(Type self, Type other) {
        Objects.requireNonNull(self, "self");
        Objects.requireNonNull(other, "other");
        if (!self.isObject() || !other.isObject()) {
            return self.system().bottom();
        }
        return self.asGeneric()
                .flatMap(left -> other.asGeneric().map(right -> concatObjectTypes(left, right)))
                .orElseGet(() -> self.system().bottom());
    }

    public static Type concatObjectTypes(Type.GenericType self, Type.GenericType other) {
        Objects.requireNonNull(self, "self");
        Objects.requireNonNull(other, "other");
        if (!self.isObject() || !other.isObject()) {
            return self.system().bottom();
        }

        List<TypeParameter> selfParams = self.genericParameters();
        List<TypeParameter> otherParams = other.genericParameters();

        Map<String, TypeParameter.Named> otherNamed = new HashMap<>();
        Map<ConstrainedKey, TypeParameter.Constrained> otherConstrained = new HashMap<>();
        Optional<Type> otherSpreadType = Optional.empty();

        for (TypeParameter param : otherParams) {
            switch (param) {
                case TypeParameter.Named named -> otherNamed.putIfAbsent(named.name(), named);
                case TypeParameter.Constrained constrained -> otherConstrained.putIfAbsent(
                        new ConstrainedKey(constrained.keyword(), constrained.value()), constrained);
                case TypeParameter.Spread spread -> {
                    if (otherSpreadType.isEmpty()) {
                        otherSpreadType = Optional.of(spread.type());
                    }
                }
                case TypeParameter.Positional ignored -> {}
            }
        }

        List<TypeParameter> mergedParams = new ArrayList<>();
        Set<String> processedRightNamed = new HashSet<>();
        Set<ConstrainedKey> processedRightConstrained = new HashSet<>();

        // 1. Merge left properties against right properties / right spread
        for (TypeParameter tp1 : selfParams) {
            if (tp1 instanceof TypeParameter.Named n1) {
                TypeParameter.Named n2 = otherNamed.get(n1.name());
                if (n2 != null) {
                    mergedParams.add(n2.optional()
                            ? new TypeParameter.Named(n1.type().union(n2.type()), n1.name(), n1.optional())
                            : n2);
                    processedRightNamed.add(n1.name());
                } else if (otherSpreadType.isPresent()) {
                    Type spread = otherSpreadType.get();
                    if (!spread.isTop()) {
                        mergedParams.add(new TypeParameter.Named(n1.type().union(spread), n1.name(), n1.optional()));
                    }
                } else {
                    mergedParams.add(n1);
                }
            } else if (tp1 instanceof TypeParameter.Constrained c1) {
                ConstrainedKey key = new ConstrainedKey(c1.keyword(), c1.value());
                TypeParameter.Constrained c2 = otherConstrained.get(key);
                if (c2 != null) {
                    mergedParams.add(c2.optional()
                            ? new TypeParameter.Constrained(
                                    c1.type().union(c2.type()), c1.keyword(), c1.value(), c1.optional())
                            : c2);
                    processedRightConstrained.add(key);
                } else if (otherSpreadType.isPresent()) {
                    Type spread = otherSpreadType.get();
                    if (!spread.isTop()) {
                        mergedParams.add(new TypeParameter.Constrained(
                                c1.type().union(spread), c1.keyword(), c1.value(), c1.optional()));
                    }
                } else {
                    mergedParams.add(c1);
                }
            }
        }

        // 2. Append remaining right properties
        for (TypeParameter tp2 : otherParams) {
            if (tp2 instanceof TypeParameter.Named n2 && !processedRightNamed.contains(n2.name())) {
                mergedParams.add(n2);
            } else if (tp2 instanceof TypeParameter.Constrained c2
                    && !processedRightConstrained.contains(new ConstrainedKey(c2.keyword(), c2.value()))) {
                mergedParams.add(c2);
            }
        }

        // 3. Preserve right spread if open, otherwise left spread
        otherSpreadType
                .or(() -> findSpread(selfParams))
                .ifPresent(spread -> mergedParams.add(new TypeParameter.Spread(spread)));

        return self.template().construct(mergedParams);
    }

    private static int findFirstVariadicIndex(List<TypeParameter> params) {
        for (int i = 0; i < params.size(); i++) {
            if (params.get(i) instanceof TypeParameter.Positional pos && pos.variadic()) {
                return i;
            }
        }
        return -1;
    }

    private static Optional<Type> findSpread(List<TypeParameter> params) {
        for (TypeParameter param : params) {
            if (param instanceof TypeParameter.Spread spread) {
                return Optional.of(spread.type());
            }
        }
        return Optional.empty();
    }
}
