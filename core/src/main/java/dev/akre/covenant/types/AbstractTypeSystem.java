package dev.akre.covenant.types;

import static dev.akre.covenant.types.NormalizerUtils.cartesianProduct;
import static dev.akre.covenant.types.NormalizerUtils.unionCollector;
import static java.util.Optional.*;

import dev.akre.covenant.api.BoundOp;
import dev.akre.covenant.api.Type;
import dev.akre.covenant.api.TypeParameter;
import dev.akre.covenant.api.TypeSession;
import dev.akre.covenant.api.TypeSystem;
import dev.akre.covenant.api.TypeSystemException;
import dev.akre.covenant.api.TypeValidationException;
import dev.akre.covenant.types.parser.Parser;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@SuppressWarnings("unused")
public interface AbstractTypeSystem extends TypeSystem {

    default Type type(String name) throws java.util.NoSuchElementException {
        return find(name).orElseThrow(() -> new java.util.NoSuchElementException("Type not found: " + name));
    }

    default java.util.Optional<Type> find(String name) {
        return Optional.ofNullable(typesDef().get(name)).map(this::wrap);
    }

    @Override
    default Type expression(String expression) {
        return typeExpression(expression);
    }

    @Override
    default Type.TypeFunction typeFunction(String name) throws java.util.NoSuchElementException {
        TypeDef result = Optional.ofNullable(typesDef().get(name)).orElse(bottomDef());
        if (result instanceof ApplicableDef) {
            return (Type.TypeFunction) wrap(result);
        } else {
            throw new java.util.NoSuchElementException("Not a function: " + name);
        }
    }

    @Override
    default Type.TemplateType template(String name) throws java.util.NoSuchElementException {
        TypeDef result = Optional.ofNullable(typesDef().get(name))
                .orElseThrow(() -> new java.util.NoSuchElementException("Type not found: " + name));
        if (result instanceof TemplateType) {
            return (Type.TemplateType) wrap(result);
        } else {
            throw new java.util.NoSuchElementException("Not a template: " + name);
        }
    }

    /**
     * Returns the root {@link AbstractTypeSystem} owning base definitions (self for standalone systems,
     * parent's root for scoped {@link TypeSession}s).
     */
    default AbstractTypeSystem rootSystem() {
        return this;
    }

    @Override
    default TypeSession newSession() {
        return new DefaultTypeSession(this);
    }

    /**
     * Returns the complete map of types in this system.
     */
    Map<String, TypeDef> typesDef();

    default List<Parser<TypeExpr>> customConstraints() {
        return List.of();
    }

    default Map<String, Type> types() {
        return Collections.unmodifiableMap(
                typesDef().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, e -> wrap(e.getValue()))));
    }

    @Override
    default java.util.Set<Type> commonSubtypes(Type self, Type other) {
        return NormalizerUtils.greatestLowerBounds(this, unwrap(self), unwrap(other))
                .stream().map(this::wrap).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Returns all concrete (non-abstract) nominal descendants of the given nominal type
     * (or all concrete nominal types when given the universal top type).
     */
    default Set<NominalDef> concreteDescendants(NominalDef nominal) {
        return typesDef().values().stream()
                .filter(NominalDef.class::isInstance)
                .map(NominalDef.class::cast)
                .filter(n -> !n.attributes().contains(dev.akre.covenant.api.TypeAttribute.ABSTRACT))
                .filter(n -> nominal instanceof TopType || n.satisfiesOther(this, nominal))
                .collect(Collectors.toUnmodifiableSet());
    }

    static Map<String, Set<NominalDef>> computeConcreteDescendantsMap(Map<String, TypeDef> typesDef) {
        List<NominalDef> concreteNominals = typesDef.values().stream()
                .filter(NominalDef.class::isInstance)
                .map(NominalDef.class::cast)
                .filter(n -> !n.attributes().contains(dev.akre.covenant.api.TypeAttribute.ABSTRACT))
                .toList();

        Map<String, Set<NominalDef>> map = new HashMap<>();
        for (TypeDef def : typesDef.values()) {
            if (def instanceof NominalDef n
                    && n.attributes().contains(dev.akre.covenant.api.TypeAttribute.ABSTRACT)
                    && !(n instanceof BottomType)) {
                Set<NominalDef> descendants = concreteNominals.stream()
                        .filter(c -> n instanceof TopType || satisfiesNominal(typesDef, c, n))
                        .collect(Collectors.toUnmodifiableSet());
                map.put(n.name(), descendants);
            }
        }
        return Collections.unmodifiableMap(map);
    }

    private static boolean satisfiesNominal(
            Map<String, TypeDef> typesDef, NominalDef candidate, NominalDef target) {
        if (Objects.equals(candidate.name(), target.name())) {
            return true;
        }
        for (String parentName : candidate.parentNames()) {
            if (typesDef.get(parentName) instanceof NominalDef parent
                    && satisfiesNominal(typesDef, parent, target)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the universal top type.
     */
    TypeDef topDef();

    default OwnedTypeDef top() {
        return wrap(topDef());
    }

    /**
     * Returns the universal bottom type.
     */
    TypeDef bottomDef();

    default OwnedTypeDef bottom() {
        return wrap(bottomDef());
    }

    /**
     * Returns the null type.
     */
    TypeDef nilDef();

    default OwnedTypeDef nil() {
        return wrap(nilDef());
    }

    default TypeDef unwrap(Type type) {
        if (type == null) {
            return null;
        } else if (type instanceof OwnedTypeDef o && o.system().rootSystem() == this.rootSystem()) {
            return o.def();
        }
        throw new TypeSystemException("Type does not belong to this TypeSystem");
    }

    default List<TypeDef> unwrap(List<Type> types) {
        return types == null ? null : types.stream().map(this::unwrap).toList();
    }

    /**
     * Constructs a type using the constructor associated with an atom.
     */
    default TypeDef constructDef(String name, List<TypeDefParam> parameters) {
        TypeDef def = typesDef().get(name);
        if (!(def instanceof TemplateType template) || template.constructor() == null) {
            throw new IllegalArgumentException("Unknown type template or atom: " + name);
        }
        return template.constructor().construct(this, template, parameters);
    }

    default OwnedTypeDef construct(String name, List<TypeParameter> parameters) {
        return wrap(constructDef(name, unwrapParams(parameters)));
    }

    default List<TypeDefParam> unwrapParams(List<TypeParameter> parameters) {
        return parameters == null ? null : parameters.stream()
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


    TypeParser parser();

    /**
     * Parses a type expression string (e.g., {@code "String & ~Null"}) into a TypeDef.
     */
    default TypeDef typeExpressionDef(String expression) {
        return parser().parseDef(this, expression);
    }



    default OwnedTypeDef typeExpression(String expression) {
        return wrap(typeExpressionDef(expression));
    }

    /**
     * Look up a function by name and evaluate it with a list of TypeDefs.
     */
    @Deprecated
    default TypeDef evaluateDef(String name, List<TypeDef> args) {
        TypeDef type = typesDef().get(name);
        if (type instanceof FunctionType func) {
            return func.evaluate(this, args);
        }
        return bottomDef();
    }

    default TypeDef evaluateDef(String name, TypeDef... args) {
        return evaluateDef(typesDef().get(name), args);
    }

    default TypeDef evaluateDef(TypeDef type, TypeDef... args) {
        if (type instanceof ApplicableDef func) {
            return func.evaluate(this, List.of(args));
        }
        return bottomDef();
    }

    default OwnedTypeDef evaluate(String name, OwnedTypeDef... args) {
        return wrap(evaluateDef(name, Arrays.stream(args).map(this::unwrap).toArray(TypeDef[]::new)));
    }

    default OwnedTypeDef evaluate(String name, Type... args) {
        return wrap(evaluateDef(name, Arrays.stream(args).map(this::unwrap).toArray(TypeDef[]::new)));
    }

    default OwnedTypeDef evaluate(Type fun, Type... args) {
        return wrap(
                evaluateDef(unwrap(fun), Arrays.stream(args).map(this::unwrap).toArray(TypeDef[]::new)));
    }

    default OwnedTypeDef evaluate(OwnedTypeDef type, OwnedTypeDef... args) {
        return wrap(
                evaluateDef(unwrap(type), Arrays.stream(args).map(this::unwrap).toArray(TypeDef[]::new)));
    }

    default List<Type.TypeFunction.Overload> overloads(OwnedTypeDef type, Type... args) {
        if (unwrap(type) instanceof ApplicableDef func) {
            List<TypeDef> argDefs = Arrays.stream(args).map(this::unwrap).toList();
            return func.overloads(this, argDefs).stream().map(this::wrap).toList();
        }
        throw new UnsupportedOperationException("Type " + unwrap(type).getClass() + " is not an ApplicableDef");
    }

    /**
     * Wraps an OverloadDef with this TypeSystem into a Type.TypeFunction.Overload.
     */
    default Type.TypeFunction.Overload wrap(ApplicableDef.OverloadDef def) {
        return new Type.TypeFunction.Overload(
                wrap(def.returnType()),
                def.parameters().stream().map(this::wrap).map(Type.class::cast).toList());
    }

    default Type intersect(Type... types) {
        return wrap(intersectDef(Arrays.stream(types).map(this::unwrap).toArray(TypeDef[]::new)));
    }

    default Type union(Type... types) {
        return wrap(unionDef(Arrays.stream(types).map(this::unwrap).toArray(TypeDef[]::new)));
    }

    default OwnedTypeDef negate(OwnedTypeDef type) {
        return wrap(negateDef(unwrap(type)));
    }

    default TypeDef construct(TypeDef target, List<TypeDef> args) {
        throw new NoSuchMethodError();
    }

    default boolean satisfies(TypeDef self, TypeDef other) {
        // check A & ~B = bottom
        return intersectDef(self, negateDef(other)).equals(bottomDef());
    }

    @Override
    default boolean isAssignableTo(Type self, Type other) {
        return self instanceof OwnedTypeDef s
                && other instanceof OwnedTypeDef o
                && s.system().rootSystem() == this.rootSystem()
                && o.system().rootSystem() == this.rootSystem()
                && !bottomDef().equals(unwrap(s))
                && satisfies(unwrap(s), unwrap(o));
    }

    default boolean isEquivalentTo(OwnedTypeDef self, OwnedTypeDef other) {
        return (unwrap(self) instanceof BottomType && unwrap(other) instanceof BottomType)
                || (self.isAssignableTo(other) && self.isAssignableFrom(other));
    }

    // --- Programmatic Literals & Built-in Constraint Factories ---

    @Override
    default Type literal(String value) {
        Objects.requireNonNull(value, "value must not be null");
        ValueConstraint constraint = new StringConstraint(ValueConstraint.Operator.EQ, value);
        return wrap(find("String")
                .map(base -> intersectDef(unwrap(base), constraint))
                .orElse(constraint));
    }

    @Override
    default Type literal(long value) {
        ValueConstraint constraint = new NumberConstraint(ValueConstraint.Operator.EQ, BigDecimal.valueOf(value));
        return wrap(find("Int")
                .or(() -> find("Number"))
                .map(base -> intersectDef(unwrap(base), constraint))
                .orElse(constraint));
    }

    @Override
    default Type literal(double value) {
        ValueConstraint constraint = new NumberConstraint(ValueConstraint.Operator.EQ, BigDecimal.valueOf(value));
        return wrap(find("Float")
                .or(() -> find("Number"))
                .map(base -> intersectDef(unwrap(base), constraint))
                .orElse(constraint));
    }

    @Override
    default Type literal(BigDecimal value) {
        Objects.requireNonNull(value, "value must not be null");
        ValueConstraint constraint = new NumberConstraint(ValueConstraint.Operator.EQ, value);
        return wrap(find("Number")
                .map(base -> intersectDef(unwrap(base), constraint))
                .orElse(constraint));
    }

    @Override
    default Type literal(boolean value) {
        ValueConstraint constraint = new BooleanConstraint(ValueConstraint.Operator.EQ, value);
        return wrap(find("Bool")
                .map(base -> intersectDef(unwrap(base), constraint))
                .orElse(constraint));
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

    default TypeDef unionDef(TypeDef... types) {
        // Concatenate OR branches, graft overlaps, identity is bottom
        return Arrays.stream(types).flatMap(TypeSystemUtils::unionStream).collect(unionCollector(this));
    }

    default TypeDef intersectTypes(TypeDef[] types) {
        // Define the intersection operation
        BinaryOperator<TypeDef> intersectWith = (self, other) -> Stream.of(self, other)
                .flatMap(TypeSystemUtils::intersectionStream)
                .collect(NormalizerUtils.intersectionCollector(this));

        // Pairwise Cartesian product of ORs, prune AND leaves, identity is top
        return Arrays.stream(types)
                .reduce(cartesianProduct(intersectWith, bottomDef(), unionCollector(this)))
                .orElseGet(this::topDef);
    }

    default TypeDef negateDef(TypeDef type) {
        return switch (type) {
            // ~(A | B) -> ~A & ~B
            // ~Bottom -> Top
            case UnionType u ->
                u.members().stream()
                        .map(this::negateDef)
                        .reduce(this::intersectDef)
                        .orElseGet(this::topDef);
            // ~(A & B) -> ~A | ~B
            // ~Top -> Bottom
            case IntersectionType i ->
                i.members().stream().map(this::negateDef).reduce(this::unionDef).orElseGet(this::bottomDef);
            // ~(~A) -> A
            case NegationType n -> n.inner();
            case TopType __ -> bottomDef();
            case BottomType __ -> topDef();
            // Constraint Inversion
            default ->
                ofNullable(type.invert(this))
                        .map(c -> c.stream().reduce(this::unionDef).orElseGet(this::bottomDef))
                        .orElseGet(() -> new NegationType(type));
        };
    }

    default TypeDef intersectDef(TypeDef... types) {
        if (types.length == 0) {
            return topDef();
        } else if (Arrays.asList(types).contains(bottomDef())) {
            return bottomDef();
        } else if (Arrays.stream(types).allMatch(ApplicableDef.class::isInstance)) {
            return intersectFunctions(types);
        } else {
            return intersectTypes(types);
        }
    }

    default TypeDef intersectFunctions(TypeDef[] types) {
        return new FunctionType(Arrays.stream(types)
                .flatMap(TypeSystemUtils::signatureStream)
                .collect(Collectors.toCollection(java.util.LinkedHashSet::new)));
    }

    /**
     * Wraps a TypeDef with this TypeSystem into an OwnedTypeDef.
     */
    default OwnedTypeDef wrap(TypeDef def) {
        return OwnedTypeDef.create(this, def);
    }

    default OwnedTypeDef adopt(Type type) {
        if (type instanceof OwnedTypeDef o) {
            return wrap(unwrap(o));
        } else {
            throw new TypeSystemException("Cannot adopt type not managed by Covenant: " + type);
        }
    }
}
