package dev.akre.covenant.types;

import dev.akre.covenant.api.TypeSystem;
import dev.akre.covenant.api.TypeSystemBuilder;
import dev.akre.covenant.api.TypeValidationException;
import dev.akre.covenant.types.AbstractTypeSystemBuilder.PatternConstructor.Pattern;
import dev.akre.covenant.types.parser.Parser;

import java.util.*;
import java.util.function.BiFunction;

import static dev.akre.covenant.types.TypeSystemUtils.updateNominalDef;

/**
 * Base class for AbstractTypeSystem builders, supporting a flat, fluent DSL.
 * @param <B> The type of the builder subclass.
 * @param <S> The type of the AbstractTypeSystem being built.
 */
@SuppressWarnings("unused")
public abstract class AbstractTypeSystemBuilder<B extends AbstractTypeSystemBuilder<B, S>, S extends AbstractTypeSystem>
        implements AbstractTypeSystem, TypeSystemBuilder {

    protected TypeDef lastType;
    protected final BiFunction<Map<String, TypeDef>, TypeParser, S> builder;
    protected final Map<String, TypeDef> types;
    protected final List<Parser<TypeExpr>> customConstraints;

    protected AbstractTypeSystemBuilder(Map<String, TypeDef> types, SequencedCollection<Parser<TypeExpr>> parsers, BiFunction<Map<String, TypeDef>, TypeParser, S> builder) {
        this.types = new LinkedHashMap<>(types);
        this.customConstraints = new ArrayList<>(parsers);
        this.builder = builder;
    }

    @Override
    public B extend(TypeSystem base) {
        if (base instanceof AbstractTypeSystem ats) {
            this.types.putAll(ats.typesDef());
            for (Parser<TypeExpr> p : ats.parser().constraintParsers()) {
                if (!this.customConstraints.contains(p)) {
                    this.customConstraints.add(p);
                }
            }
            this.lastType = null;
            return self();
        }
        throw new TypeValidationException("Unsupported TypeSystem implementation: " + base);
    }

    protected abstract B self();

    @Override
    public Map<String, TypeDef> typesDef() {
        return types;
    }

    @Override
    public List<Parser<TypeExpr>> customConstraints() {
        return Collections.unmodifiableList(customConstraints);
    }

    @Override
    public TypeDef topDef() {
        return types.values().stream()
                .filter(TopType.class::isInstance)
                .findAny()
                .orElseThrow(() -> new IllegalStateException("Top must be defined"));
    }

    @Override
    public TypeDef bottomDef() {
        return types.values().stream()
                .filter(BottomType.class::isInstance)
                .findAny()
                .orElseThrow(() -> new IllegalStateException("Bottom must be defined"));
    }

    @Override
    public TypeDef nilDef() {
        return types.values().stream()
                .filter(t -> t.attributes().contains(dev.akre.covenant.api.TypeAttribute.NULL_SEMANTICS))
                .findFirst()
                .orElse(null);
    }

    // --- CORE ATOM DEFINITION ---

    @Override
    public B atom(String name) {
        validateName(name);
        // Defaulting to empty attributes for opt-in modifiers.
        lastType = new AtomType(name, Set.of(), EnumSet.noneOf(dev.akre.covenant.api.TypeAttribute.class));
        types.put(name, lastType);
        return self();
    }

    private void validateName(String name) {
        if (!com.google.re2j.Pattern.matches("[a-zA-Z][a-zA-Z0-9_-]*", name)) {
            throw new TypeValidationException("Invalid atom name: " + name + ". Names must be identifiers.");
        }
    }

    // --- SYSTEM ABSOLUTES & FLAGS ---

    @Override
    public B asTop() {
        if (this.types.values().stream().anyMatch(TopType.class::isInstance)) {
            throw new IllegalStateException("Top type already defined in this system.");
        }
        AtomType last = requireLastType("asTop()", AtomType.class);
        types.put(last.name(), new TopType(last.name()));
        this.lastType = null; // Black hole lock
        return self();
    }

    @Override
    public B asBottom() {
        if (types.values().stream().anyMatch(BottomType.class::isInstance)) {
            throw new IllegalStateException("Bottom type already defined in this system.");
        }
        AtomType last = requireLastType("asBottom()", AtomType.class);
        types.put(last.name(), new BottomType(last.name()));
        this.lastType = null; // Black hole lock
        return self();
    }

    @Override
    public B asNull() {
        NominalDef updated = updateNominalDef(
                this,
                requireLastType("asNull()", AtomType.class),
                null,
                dev.akre.covenant.api.TypeAttribute.NULL_SEMANTICS);
        types.put(updated.name(), updated);
        lastType = updated;
        return self();
    }

    // --- CONSTRAINT CAPABILITIES ---

    @Override
    public B supportsNumericBounds() {
        NominalDef updated = updateNominalDef(
                this,
                requireLastType("supportsNumericBounds()", NominalDef.class),
                null,
                dev.akre.covenant.api.TypeAttribute.NUMERIC_SEMANTICS);
        types.put(updated.name(), updated);
        lastType = updated;
        return self();
    }

    @Override
    public B supportsTextualBounds() {
        NominalDef updated = updateNominalDef(
                this,
                requireLastType("supportsTextualBounds()", NominalDef.class),
                null,
                dev.akre.covenant.api.TypeAttribute.STRING_SEMANTICS);
        types.put(updated.name(), updated);
        lastType = updated;
        return self();
    }

    @Override
    public B asAbstract() {
        NominalDef updated = updateNominalDef(
                this,
                requireLastType("asAbstract()", NominalDef.class),
                null,
                dev.akre.covenant.api.TypeAttribute.ABSTRACT);
        types.put(updated.name(), updated);
        lastType = updated;
        return self();
    }

    @Override
    public B asBoolean() {
        NominalDef updated = updateNominalDef(
                this,
                requireLastType("asBoolean()", NominalDef.class),
                null,
                dev.akre.covenant.api.TypeAttribute.BOOLEAN_SEMANTICS,
                List.of(
                        new BooleanConstraint(ValueConstraint.Operator.EQ, true),
                        new BooleanConstraint(ValueConstraint.Operator.EQ, false)));
        types.put(updated.name(), updated);
        lastType = updated;
        return self();
    }

    @Override
    public B asNumeric() {
        return supportsNumericBounds();
    }

    @Override
    public B asInteger() {
        NominalDef updated = updateNominalDef(
                this,
                requireLastType("asInteger()", NominalDef.class),
                null,
                dev.akre.covenant.api.TypeAttribute.INTEGER_SEMANTICS);
        types.put(updated.name(), updated);
        lastType = updated;
        return self();
    }

    @Override
    public B asString() {
        return supportsTextualBounds();
    }

    // --- HIERARCHY ---

    @Override
    public B satisfies(String parent) {
        requireLastType("satisfies()", NominalDef.class);
        lastType = updateNominalDef(this, (NominalDef) lastType, Set.of(parent), null);
        types.put(((NominalDef) lastType).name(), lastType);
        return self();
    }

    @Override
    public B satisfies(String... parent) {
        requireLastType("satisfies()", NominalDef.class);
        for (String p : parent) {
            lastType = updateNominalDef(this, (NominalDef) lastType, Set.of(p), null);
        }
        types.put(((NominalDef) lastType).name(), lastType);
        return self();
    }

    @Override
    public B satisfiedBy(String childName) {
        NominalDef last = requireLastType("satisfies()", NominalDef.class);
        TypeDef childDef = types.get(childName);
        if (childDef instanceof NominalDef child) {
            types.put(childName, updateNominalDef(this, child, Set.of(last.name()), null));
        } else {
            throw new IllegalStateException("Type " + childName + " not defined or is not a valid Atom or Template");
        }
        return self();
    }

    @Override
    public B satisfiedBy(String... childName) {
        NominalDef last = requireLastType("satisfies()", NominalDef.class);
        for (String c : childName) {
            TypeDef childDef = types.get(c);
            if (childDef instanceof NominalDef child) {
                types.put(c, updateNominalDef(this, child, Set.of(last.name()), null));
            } else {
                throw new IllegalStateException("Type " + c + " not defined or is not a valid Atom or Template");
            }
        }
        return self();
    }

    @Override
    public B closedDomain(String... expressions) {
        AtomType last = requireLastType("closedDomain()", AtomType.class);
        if (expressions == null || expressions.length == 0) {
            throw new TypeValidationException("Must provide at least one domain member for atom: " + last.name());
        }
        List<TypeDef> members = Arrays.stream(expressions)
                .map(expr -> {
                    TypeDef parsed = parser().parseDef(this, expr);
                    if (parsed == null) {
                        throw new TypeValidationException(
                                "Failed to parse domain expression for '" + last.name() + "': " + expr);
                    }
                    return parsed;
                })
                .flatMap(TypeSystemUtils::unionStream)
                .toList();
        NominalDef updated = updateNominalDef(this, last, null, null, members);
        types.put(updated.name(), updated);
        lastType = updated;
        return self();
    }

    // --- FLAT CONSTRUCTOR GRAMMAR ---

    @Override
    public B positionalPattern() {
        AtomType last = requireLastType("positionalPattern()", AtomType.class);
        lastType = TypeSystemUtils.updateTemplate(this, last, Pattern.POSITIONAL, null, null);
        types.put(last.name(), lastType);
        return self();
    }

    @Override
    public B arrayPattern() {
        AtomType last = requireLastType("arrayPattern()", AtomType.class);
        lastType = TypeSystemUtils.updateTemplate(this, last, Pattern.ARRAY, null, null)
                .withAttribute(dev.akre.covenant.api.TypeAttribute.ARRAY);
        types.put(last.name(), lastType);
        return self();
    }

    @Override
    public B objectPattern() {
        AtomType last = requireLastType("objectPattern()", AtomType.class);
        lastType = TypeSystemUtils.updateTemplate(this, last, Pattern.OBJECT, null, null)
                .withAttribute(dev.akre.covenant.api.TypeAttribute.OBJECT);
        types.put(last.name(), lastType);
        return self();
    }

    @Override
    public B minParams(int min) {
        TemplateType last = requireLastType("minParams()", TemplateType.class);
        lastType = TypeSystemUtils.updateTemplate(this, last, null, min, null);
        types.put(last.name(), lastType);
        return self();
    }

    @Override
    public B maxParams(int max) {
        TemplateType last = requireLastType("maxParams()", TemplateType.class);
        lastType = TypeSystemUtils.updateTemplate(this, last, null, null, max);
        types.put(last.name(), lastType);
        return self();
    }

    // --- ALIASES & FUNCTIONS ---

    @Override
    @SuppressWarnings("unchecked")
    public B registerConstraint(Object parser) {
        if (parser instanceof @SuppressWarnings("rawtypes")Parser p) {
            customConstraints.add((Parser<TypeExpr>) p);
        }
        return self();
    }

    @Override
    public B typeAlias(String name, String expression) {
        TypeDef type = parser().parseDef(this, expression);
        if (type == null) {
            throw new TypeValidationException(
                    "Failed to parse type expression for alias '" + name + "': " + expression);
        }
        types.put(name, type);
        this.lastType = null; // Prevent accidental modifier attachment to previous atom
        return self();
    }

    @Override
    public B functionAlias(String name, String... signatures) {
        if (types.containsKey(name)) {
            throw new IllegalStateException("Alias '" + name + "' is already defined.");
        }

        TypeDef overloadIntersection = Arrays.stream(signatures)
                .map(sig -> {
                    TypeDef type = parser().parseDef(this, sig);
                    if (type == null) {
                        throw new TypeValidationException(
                                "Failed to parse function signature for '" + name + "': " + sig);
                    }
                    return type;
                })
                .reduce(this::intersectDef)
                .orElseThrow(() ->
                        new TypeValidationException("Must provide at least one signature for function: " + name));

        types.put(name, overloadIntersection);
        this.lastType = null;
        return self();
    }

    // --- TERMINATION ---

    @Override
    public S build() {
        // add an unnamed top and bottom if not present
        if (this.types.values().stream().noneMatch(TopType.class::isInstance)) {
            types.put("__unnamed_top__", new TopType("__unnamed_top__"));
        }
        if (this.types.values().stream().noneMatch(BottomType.class::isInstance)) {
            types.put("__unnamed_bottom__", new BottomType("__unnamed_bottom__"));
        }
        return builder.apply(types, new TypeParser(customConstraints));
    }

    private <T extends TypeDef> T requireLastType(String operation, Class<T> cls) {
        if (lastType == null) {
            throw new IllegalStateException("No active atom context for " + operation + ". Call .atom() first.");
        } else if (!cls.isInstance(lastType)) {
            throw new IllegalStateException("Atom context for " + operation + " expected to be " + cls + " but was "
                    + lastType.getClass() + ".");
        } else {
            return cls.cast(lastType);
        }
    }

    // --- INTERNAL CONSTRUCTOR RECORDS ---

    public record PatternConstructor(Pattern pattern, int min, int max) implements TypeConstructor {
        public enum Pattern {
            POSITIONAL,
            ARRAY,
            OBJECT
        }

        public PatternConstructor(Pattern pattern) {
            this(pattern, 0, Integer.MAX_VALUE);
        }

        @Override
        public TypeDef construct(
                AbstractTypeSystem system, TemplateType origin, List<TypeDefParam> parameters) {
            if (parameters.size() < min || parameters.size() > max) {
                throw new TypeValidationException(String.format(
                        "Invalid number of parameters for %s. Expected [%d, %d], found %d",
                        origin.name(), min, max, parameters.size()));
            }
            TemplateType template = Objects.requireNonNull(origin);

            // SOUNDNESS: If any required parameter is bottom, the entire object/array is bottom.
            for (TypeDefParam p : parameters) {
                if (p instanceof TypeDefParam.Named n && !n.optional() && system.wrap(n.type()).isBottom()) {
                    return system.bottomDef();
                }
                if (p instanceof TypeDefParam.Positional pos && !pos.variadic() && system.wrap(pos.type()).isBottom()) {
                    return system.bottomDef();
                }
            }

            return new GenericTypeDef(template, pattern, parameters);
        }
    }

    @Override
    public TypeParser parser() {
        return new TypeParser(customConstraints);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AbstractTypeSystem that)) return false;
        return Objects.equals(this.typesDef(), that.typesDef());
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.typesDef());
    }
}
