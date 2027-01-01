package dev.akre.covenant.types;

import static dev.akre.covenant.types.NormalizerUtils.cartesianProduct;
import static dev.akre.covenant.types.NormalizerUtils.unionCollector;
import static java.util.Optional.ofNullable;

import dev.akre.covenant.api.BoundOp;
import dev.akre.covenant.api.Type;
import dev.akre.covenant.api.TypeAttribute;
import dev.akre.covenant.api.TypeParameter;
import dev.akre.covenant.api.TypeSystem;
import dev.akre.covenant.api.TypeSystemException;
import dev.akre.covenant.api.TypeValidationException;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Internal Covenant type engine extending the public {@link TypeSystem} API.
 * <p>
 * Pure {@link TypeDef} algebra methods use typed signatures (or {@code *Def} names where needed to
 * distinguish from {@link TypeSystem} getters), while the default {@link TypeSystem} methods act as
 * the thin ownership-checked adapter via {@link OwnedTypeDef}.
 */
public interface TypeEngine extends TypeSystem {

    // --- Core Engine State ---

    Map<String, TypeDef> typeDefs();

    TypeParser parser();

    TypeDef topDef();

    TypeDef bottomDef();

    TypeDef nilDef();

    default Optional<TypeDef> findDef(String name) {
        return Optional.ofNullable(typeDefs().get(name));
    }

    default TypeDef lookupDef(String name) {
        return findDef(name).orElseThrow(() -> new NoSuchElementException("Type not found: " + name));
    }

    /**
     * Returns all concrete (non-abstract) nominal descendants of the given nominal type
     * (or all concrete nominal types when given the universal top type).
     */
    default Set<NominalDef> concreteDescendants(NominalDef nominal) {
        return typeDefs().values().stream()
                .filter(NominalDef.class::isInstance)
                .map(NominalDef.class::cast)
                .filter(n -> !n.attributes().contains(TypeAttribute.ABSTRACT))
                .filter(n -> nominal instanceof TopType || n.satisfiesOther(this, nominal))
                .collect(Collectors.toUnmodifiableSet());
    }

    static Map<String, Set<NominalDef>> computeConcreteDescendantsMap(Map<String, TypeDef> typeDefs) {
        List<NominalDef> concreteNominals = typeDefs.values().stream()
                .filter(NominalDef.class::isInstance)
                .map(NominalDef.class::cast)
                .filter(n -> !n.attributes().contains(TypeAttribute.ABSTRACT))
                .toList();

        Map<String, Set<NominalDef>> map = new HashMap<>();
        for (TypeDef def : typeDefs.values()) {
            if (def instanceof NominalDef n
                    && n.attributes().contains(TypeAttribute.ABSTRACT)
                    && !(n instanceof BottomType)) {
                Set<NominalDef> descendants = concreteNominals.stream()
                        .filter(c -> n instanceof TopType || satisfiesNominal(typeDefs, c, n))
                        .collect(Collectors.toUnmodifiableSet());
                map.put(n.name(), descendants);
            }
        }
        return Collections.unmodifiableMap(map);
    }

    private static boolean satisfiesNominal(
            Map<String, TypeDef> typeDefs, NominalDef candidate, NominalDef target) {
        if (Objects.equals(candidate.name(), target.name())) {
            return true;
        }
        for (String parentName : candidate.parentNames()) {
            if (typeDefs.get(parentName) instanceof NominalDef parent
                    && satisfiesNominal(typeDefs, parent, target)) {
                return true;
            }
        }
        return false;
    }

    // --- Pure TypeDef Algebra ---

    default TypeDef parseDef(String expression) {
        return parser().parseDef(this, expression);
    }

    default TypeDef constructDef(String name, List<TypeDefParam> parameters) {
        TypeDef def = typeDefs().get(name);
        if (!(def instanceof TemplateType template) || template.constructor() == null) {
            throw new IllegalArgumentException("Unknown type template or atom: " + name);
        }
        return template.constructor().construct(this, template, parameters);
    }

    default TypeDef evaluateDef(TypeDef fn, List<TypeDef> args) {
        if (fn instanceof ApplicableDef applicable) {
            return applicable.evaluate(this, args);
        }
        return bottomDef();
    }

    default Set<TypeDef> commonSubtypeDefs(TypeDef self, TypeDef other) {
        return NormalizerUtils.greatestLowerBounds(this, self, other);
    }

    default boolean isSubtypeOf(TypeDef self, TypeDef other) {
        return intersect(self, negateDef(other)).equals(bottomDef());
    }

    default boolean isAssignableDef(TypeDef self, TypeDef other) {
        return !bottomDef().equals(self) && isSubtypeOf(self, other);
    }

    default TypeDef union(TypeDef first, TypeDef... rest) {
        return Stream.concat(Stream.of(first), Stream.of(rest))
                .flatMap(TypeSystemUtils::unionStream)
                .collect(unionCollector(this));
    }

    default TypeDef union(Collection<? extends TypeDef> types) {
        return types.stream()
                .flatMap(TypeSystemUtils::unionStream)
                .collect(unionCollector(this));
    }

    default TypeDef intersect(TypeDef first, TypeDef... rest) {
        if (rest.length == 0) {
            return first;
        }
        List<TypeDef> all = new java.util.ArrayList<>(1 + rest.length);
        all.add(first);
        Collections.addAll(all, rest);
        return intersect(all);
    }

    default TypeDef intersect(Collection<? extends TypeDef> types) {
        if (types.isEmpty()) {
            return topDef();
        }
        if (types.contains(bottomDef())) {
            return bottomDef();
        }
        if (types.stream().allMatch(ApplicableDef.class::isInstance)) {
            return new FunctionType(types.stream()
                    .flatMap(TypeSystemUtils::signatureStream)
                    .collect(Collectors.toCollection(LinkedHashSet::new)));
        }
        BinaryOperator<TypeDef> intersectWith = (self, other) -> Stream.of(self, other)
                .flatMap(TypeSystemUtils::intersectionStream)
                .collect(NormalizerUtils.intersectionCollector(this));

        return types.stream()
                .map(TypeDef.class::cast)
                .reduce(cartesianProduct(intersectWith, bottomDef(), unionCollector(this)))
                .orElseGet(this::topDef);
    }

    default TypeDef negateDef(TypeDef type) {
        return switch (type) {
            case UnionType u ->
                u.members().stream()
                        .map(this::negateDef)
                        .reduce(this::intersect)
                        .orElseGet(this::topDef);
            case IntersectionType i ->
                i.members().stream()
                        .map(this::negateDef)
                        .reduce(this::union)
                        .orElseGet(this::bottomDef);
            case NegationType n -> n.inner();
            case TopType __ -> bottomDef();
            case BottomType __ -> topDef();
            default ->
                ofNullable(type.invert(this))
                        .map(c -> c.stream().reduce(this::union).orElseGet(this::bottomDef))
                        .orElseGet(() -> new NegationType(type));
        };
    }

    // --- Ownership Boundary (Wrap / Unwrap) ---

    default OwnedTypeDef wrap(TypeDef def) {
        return OwnedTypeDef.create(this, def);
    }

    default Type.TypeFunction.Overload wrap(ApplicableDef.OverloadDef def) {
        return new Type.TypeFunction.Overload(
                wrap(def.returnType()),
                def.parameters().stream().map(this::wrap).map(Type.class::cast).toList());
    }

    default TypeDef unwrap(Type type) {
        Objects.requireNonNull(type, "type must not be null");
        if (type instanceof OwnedTypeDef o && o.system() == this) {
            return o.def();
        }
        throw new TypeSystemException("Type does not belong to this TypeSystem");
    }

    default List<TypeDef> unwrap(Collection<? extends Type> types) {
        Objects.requireNonNull(types, "types must not be null");
        return types.stream().map(this::unwrap).toList();
    }

    default List<TypeDefParam> unwrapParams(List<TypeParameter> parameters) {
        Objects.requireNonNull(parameters, "parameters must not be null");
        return parameters.stream()
                .map(p -> (TypeDefParam) switch (p) {
                    case TypeParameter.Positional pos ->
                            new TypeDefParam.Positional(unwrap(pos.type()), pos.index(), pos.variadic());
                    case TypeParameter.Named n ->
                            new TypeDefParam.Named(unwrap(n.type()), n.name(), n.optional());
                    case TypeParameter.Constrained c -> {
                        TypeExpr expr = parser().parse(c.keyword() + " " + c.value());
                        if (expr instanceof TypeExpr.ConstraintExpr ce) {
                            yield new TypeDefParam.Constrained(unwrap(c.type()), ce.constraint(), c.optional());
                        }
                        throw new IllegalArgumentException("Invalid constraint: " + c.keyword() + " " + c.value());
                    }
                    case TypeParameter.Spread s ->
                            new TypeDefParam.Spread(unwrap(s.type()));
                })
                .toList();
    }

    // --- TypeSystem Public API Default Implementations ---

    @Override
    default Type type(String name) throws NoSuchElementException {
        return wrap(lookupDef(name));
    }

    @Override
    default Optional<Type> find(String name) {
        return findDef(name).map(this::wrap);
    }

    @Override
    default Type expression(String expression) {
        return wrap(parseDef(expression));
    }

    @Override
    default Type.TypeFunction typeFunction(String name) throws NoSuchElementException {
        TypeDef result = findDef(name).orElse(bottomDef());
        if (result instanceof ApplicableDef) {
            return (Type.TypeFunction) wrap(result);
        }
        throw new NoSuchElementException("Not a function: " + name);
    }

    @Override
    default Type.TemplateType template(String name) throws NoSuchElementException {
        TypeDef result = lookupDef(name);
        if (result instanceof TemplateType) {
            return (Type.TemplateType) wrap(result);
        }
        throw new NoSuchElementException("Not a template: " + name);
    }

    @Override
    default Map<String, Type> types() {
        return Collections.unmodifiableMap(
                typeDefs().entrySet().stream()
                        .collect(Collectors.toMap(Map.Entry::getKey, e -> wrap(e.getValue()))));
    }

    @Override
    default OwnedTypeDef top() {
        return wrap(topDef());
    }

    @Override
    default OwnedTypeDef bottom() {
        return wrap(bottomDef());
    }

    @Override
    default OwnedTypeDef nil() {
        return wrap(nilDef());
    }

    @Override
    default Set<Type> commonSubtypes(Type self, Type other) {
        return commonSubtypeDefs(unwrap(self), unwrap(other)).stream()
                .map(this::wrap)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    default boolean isAssignableTo(Type self, Type other) {
        return self instanceof OwnedTypeDef s
                && other instanceof OwnedTypeDef o
                && s.system() == this
                && o.system() == this
                && isAssignableDef(s.def(), o.def());
    }

    @Override
    default Type unionAll(Collection<? extends Type> types) {
        return wrap(union(unwrap(types)));
    }

    @Override
    default Type intersectAll(Collection<? extends Type> types) {
        return wrap(intersect(unwrap(types)));
    }

    @Override
    default OwnedTypeDef evaluate(String name, Type... args) {
        return wrap(evaluateDef(typeDefs().get(name), unwrap(List.of(args))));
    }

    @Override
    default OwnedTypeDef adopt(Type type) {
        if (type instanceof OwnedTypeDef o && o.system() == this) {
            return o;
        }
        throw new TypeSystemException("Type does not belong to this TypeSystem: " + type);
    }

    // --- Programmatic Literals & Built-in Constraint Factories ---

    @Override
    default Type literal(Type baseType, String value) {
        Objects.requireNonNull(baseType, "baseType must not be null");
        Objects.requireNonNull(value, "value must not be null");
        return wrap(intersect(unwrap(baseType), new StringConstraint(ValueConstraint.Operator.EQ, value)));
    }

    @Override
    default Type literal(Type baseType, long value) {
        Objects.requireNonNull(baseType, "baseType must not be null");
        return wrap(intersect(
                unwrap(baseType), new NumberConstraint(ValueConstraint.Operator.EQ, BigDecimal.valueOf(value))));
    }

    @Override
    default Type literal(Type baseType, double value) {
        Objects.requireNonNull(baseType, "baseType must not be null");
        return wrap(intersect(
                unwrap(baseType), new NumberConstraint(ValueConstraint.Operator.EQ, BigDecimal.valueOf(value))));
    }

    @Override
    default Type literal(Type baseType, BigDecimal value) {
        Objects.requireNonNull(baseType, "baseType must not be null");
        Objects.requireNonNull(value, "value must not be null");
        return wrap(intersect(unwrap(baseType), new NumberConstraint(ValueConstraint.Operator.EQ, value)));
    }

    @Override
    default Type literal(Type baseType, boolean value) {
        Objects.requireNonNull(baseType, "baseType must not be null");
        return wrap(intersect(unwrap(baseType), new BooleanConstraint(ValueConstraint.Operator.EQ, value)));
    }

    @Override
    default Type symbol(String symbol) {
        Objects.requireNonNull(symbol, "symbol must not be null");
        return wrap(new SymbolType(symbol));
    }

    @Override
    default Type numericBound(BoundOp op, BigDecimal value) {
        Objects.requireNonNull(value, "value must not be null");
        return wrap(new NumberConstraint(toValueOperator(op), value));
    }

    @Override
    default Type stringBound(BoundOp op, String value) {
        Objects.requireNonNull(value, "value must not be null");
        return wrap(new StringConstraint(toValueOperator(op), value));
    }

    @Override
    default Type booleanBound(BoundOp op, boolean value) {
        Objects.requireNonNull(op, "op must not be null");
        if (op != BoundOp.EQ && op != BoundOp.NEQ) {
            throw new TypeValidationException("Unsupported boolean bound operator: " + op);
        }
        return wrap(new BooleanConstraint(toValueOperator(op), value));
    }

    @Override
    default Type matching(String regex) {
        Objects.requireNonNull(regex, "regex must not be null");
        return wrap(new RegexConstraint(ValueConstraint.Operator.MATCHES, regex));
    }

    @Override
    default Type notMatching(String regex) {
        Objects.requireNonNull(regex, "regex must not be null");
        return wrap(new RegexConstraint(ValueConstraint.Operator.NOT_MATCHES, regex));
    }

    @Override
    default Type lengthBetween(Integer min, Integer max) {
        return wrap(new LengthConstraint(min, max));
    }

    private static ValueConstraint.Operator toValueOperator(BoundOp op) {
        return switch (Objects.requireNonNull(op, "op must not be null")) {
            case EQ -> ValueConstraint.Operator.EQ;
            case NEQ -> ValueConstraint.Operator.NEQ;
            case GT -> ValueConstraint.Operator.GT;
            case GTE -> ValueConstraint.Operator.GTE;
            case LT -> ValueConstraint.Operator.LT;
            case LTE -> ValueConstraint.Operator.LTE;
        };
    }
}
