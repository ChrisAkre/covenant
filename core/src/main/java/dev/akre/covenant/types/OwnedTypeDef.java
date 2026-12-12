package dev.akre.covenant.types;

import dev.akre.covenant.api.PropertyPresence;
import dev.akre.covenant.api.Type;
import dev.akre.covenant.api.TypeAttribute;
import dev.akre.covenant.api.TypeParameter;
import dev.akre.covenant.api.TypeValidationException;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Opaque handle pairing a canonical {@link TypeDef} with its owning {@link AbstractTypeSystem}.
 * <p>
 * Distinct concrete subclasses model generic objects, generic arrays/tuples, templates, functions,
 * bottom, and scalar/container values so Java {@code instanceof} checks never misfire across kinds.
 */
@SuppressWarnings("unused")
public sealed class OwnedTypeDef implements Type
        permits OwnedTypeDef.Generic,
                OwnedTypeDef.Template,
                OwnedTypeDef.Function,
                OwnedTypeDef.Bottom,
                OwnedTypeDef.Value {

    private final AbstractTypeSystem system;
    private final TypeDef def;
    private final int attributeBits;

    protected OwnedTypeDef(AbstractTypeSystem system, TypeDef def) {
        this.system = Objects.requireNonNull(system, "system must not be null");
        this.def = Objects.requireNonNull(def, "def must not be null");
        this.attributeBits = computeAttributeBits(def);
    }

    public static OwnedTypeDef create(AbstractTypeSystem system, TypeDef def) {
        if (def == null) {
            return null;
        }
        if (def instanceof BottomType || def.equals(system.bottomDef())) {
            return new Bottom(system, def);
        }
        if (def instanceof GenericTypeDef gen) {
            return gen.pattern() == AbstractTypeSystemBuilder.PatternConstructor.Pattern.OBJECT
                    ? new ObjectGeneric(system, gen)
                    : new ArrayGeneric(system, gen);
        }
        if (def instanceof dev.akre.covenant.types.TemplateType tmpl) {
            return new Template(system, tmpl);
        }
        if (def instanceof ApplicableDef app) {
            return new Function(system, app);
        }
        return new Value(system, def);
    }

    private static int computeAttributeBits(TypeDef def) {
        int bits = singleAttributeBits(def);
        if (def instanceof IntersectionType i) {
            for (TypeDef member : i.members()) {
                bits |= singleAttributeBits(member);
            }
        }
        return bits;
    }

    private static int singleAttributeBits(TypeDef def) {
        int bits = toBitMask(def.attributes());
        if (def instanceof StringConstraint || def instanceof RegexConstraint) {
            bits |= (1 << TypeAttribute.STRING_SEMANTICS.ordinal());
        } else if (def instanceof NumberConstraint) {
            bits |= (1 << TypeAttribute.NUMERIC_SEMANTICS.ordinal());
        } else if (def instanceof BooleanConstraint) {
            bits |= (1 << TypeAttribute.BOOLEAN_SEMANTICS.ordinal());
        }
        return bits;
    }

    private static int toBitMask(EnumSet<TypeAttribute> attrs) {
        int bits = 0;
        for (TypeAttribute attr : attrs) {
            bits |= (1 << attr.ordinal());
        }
        return bits;
    }

    @Override
    public AbstractTypeSystem system() {
        return system;
    }

    public TypeDef def() {
        return def;
    }

    @Override
    public boolean is(TypeAttribute typeAttribute) {
        return (attributeBits & (1 << typeAttribute.ordinal())) != 0;
    }

    @Override
    public EnumSet<TypeAttribute> attributes() {
        EnumSet<TypeAttribute> result = EnumSet.noneOf(TypeAttribute.class);
        for (TypeAttribute attr : TypeAttribute.values()) {
            if ((attributeBits & (1 << attr.ordinal())) != 0) {
                result.add(attr);
            }
        }
        return result;
    }

    @Override
    public boolean isObject() {
        return false;
    }

    @Override
    public boolean isArray() {
        return false;
    }

    @Override
    public boolean isPrimitive() {
        return TypeSystemUtils.isPrimitive(def);
    }

    @Override
    public boolean isAssignableFrom(Type other) {
        if (other instanceof OwnedTypeDef o) {
            return isAssignableFrom(o);
        }
        return false;
    }

    public boolean isAssignableTo(OwnedTypeDef other) {
        return system.isAssignableTo(this, other);
    }

    public boolean isAssignableFrom(OwnedTypeDef other) {
        return system.isAssignableTo(other, this);
    }

    public boolean equivalentTo(OwnedTypeDef other) {
        return isEquivalentTo(other);
    }

    @Override
    public OwnedTypeDef negate() {
        return system.negate(this);
    }

    @Override
    public Type union(Type other, Type... rest) {
        TypeDef[] defs = new TypeDef[2 + rest.length];
        defs[0] = def;
        defs[1] = system.unwrap(system.adopt(other));
        for (int i = 0; i < rest.length; i++) {
            defs[2 + i] = system.unwrap(system.adopt(rest[i]));
        }
        return system.wrap(system.unionDef(defs));
    }

    @Override
    public Type intersect(Type other, Type... rest) {
        TypeDef[] defs = new TypeDef[2 + rest.length];
        defs[0] = def;
        defs[1] = system.unwrap(system.adopt(other));
        for (int i = 0; i < rest.length; i++) {
            defs[2 + i] = system.unwrap(system.adopt(rest[i]));
        }
        return system.wrap(system.intersectDef(defs));
    }

    @Override
    public String repr() {
        return def.repr();
    }

    @Override
    public @NonNull String toString() {
        return def.repr();
    }

    @Override
    public OwnedTypeDef termAt(String segment) {
        return system.wrap(TypeSystemUtils.termAt(system, def, segment));
    }

    public OwnedTypeDef termAt(OwnedTypeDef segment) {
        return system.wrap(TypeSystemUtils.termAt(system, def, segment.def));
    }

    public OwnedTypeDef termAt(List<String> segments) {
        return system.wrap(TypeSystemUtils.termAt(system, def, segments));
    }

    @Override
    public List<Type> unionBranches() {
        if (isBottom()) {
            return List.of();
        }
        if (def instanceof UnionType u) {
            return u.members().stream().<Type>map(system::wrap).toList();
        }
        return List.of(this);
    }

    @Override
    public Type property(String name) {
        return system.wrap(extractPropertyDef(def, name));
    }

    @Override
    public PropertyPresence propertyPresence(String name) {
        return propertyPresenceDef(def, name);
    }

    @Override
    public Type elementAt(long index) {
        return system.wrap(extractArrayIndexDef(def, index));
    }

    @Override
    public Type slice(Long start, Long end, long step) {
        return system.wrap(extractArraySliceDef(def, start, end, step));
    }

    @Override
    public Type valueType() {
        return system.wrap(TypeSystemUtils.valueTypeOf(system, def));
    }

    @Override
    public Type allChildren() {
        return system.wrap(extractAllChildrenDef(def));
    }

    @Override
    public List<Type> childCandidates() {
        List<Type> out = new ArrayList<>();
        collectChildCandidates(def, out);
        return out;
    }

    @Override
    public Type descendants() {
        Set<TypeDef> collected = new LinkedHashSet<>();
        collectDescendantsInto(def, collected);
        if (collected.isEmpty()) {
            return system.bottom();
        }
        Type result = system.bottom();
        for (TypeDef member : collected) {
            Type t = system.wrap(member);
            if (!t.isBottom()) {
                result = result.isBottom() ? t : result.union(t);
            }
        }
        return result;
    }

    @Override
    public Type close() {
        return system.wrap(closeDef(def));
    }

    @Override
    public Optional<String> literalValue() {
        return extractLiteralValue(def);
    }

    @Override
    public Optional<String> regexPattern() {
        return extractRegexPattern(def);
    }

    @Override
    public Optional<String> nominalName() {
        if (def instanceof NominalDef n) {
            return Optional.of(n.name());
        }
        return Optional.empty();
    }

    // --- Structural Decomposition Helpers ---

    private TypeDef extractPropertyDef(TypeDef raw, String propertyName) {
        if (raw instanceof BottomType || raw.equals(system.bottomDef())) {
            return system.bottomDef();
        }
        if (raw instanceof TopType) {
            return system.topDef();
        }
        if (raw instanceof UnionType union) {
            List<TypeDef> branches = new ArrayList<>();
            for (TypeDef member : union.members()) {
                TypeDef extracted = extractPropertyDef(member, propertyName);
                if (!extracted.equals(system.bottomDef())) {
                    branches.add(extracted);
                }
            }
            return branches.isEmpty() ? system.bottomDef() : system.unionDef(branches.toArray(TypeDef[]::new));
        }
        if (raw instanceof IntersectionType intersection) {
            TypeDef result = null;
            for (TypeDef member : intersection.members()) {
                if (member instanceof GenericTypeDef || member instanceof NominalDef) {
                    TypeDef extracted = extractPropertyDef(member, propertyName);
                    result = (result == null) ? extracted : system.intersectDef(result, extracted);
                }
            }
            return result != null ? result : system.bottomDef();
        }
        if (raw instanceof GenericTypeDef gen) {
            if (gen.pattern() != AbstractTypeSystemBuilder.PatternConstructor.Pattern.OBJECT) {
                return system.bottomDef();
            }
            TypeDefParam named = gen.findNamed(propertyName);
            if (named != null) {
                return named.type();
            }
            List<TypeDef> constrainedMatches = new ArrayList<>();
            for (TypeDefParam tp : gen.parameters()) {
                if (tp instanceof TypeDefParam.Constrained c && TypeSystemUtils.matches(c, propertyName)) {
                    constrainedMatches.add(c.type());
                }
            }
            if (!constrainedMatches.isEmpty()) {
                return system.intersectDef(constrainedMatches.toArray(TypeDef[]::new));
            }
            TypeDef spread = gen.spreadParam();
            if (!(spread instanceof BottomType) && !spread.equals(system.bottomDef())) {
                return spread;
            }
            return system.bottomDef();
        }
        if (raw instanceof NominalDef nom) {
            if (nom.attributes().contains(TypeAttribute.OBJECT)) {
                return system.topDef();
            }
            return system.bottomDef();
        }
        return system.bottomDef();
    }

    private PropertyPresence propertyPresenceDef(TypeDef raw, String name) {
        if (raw instanceof GenericTypeDef gen) {
            if (gen.pattern() != AbstractTypeSystemBuilder.PatternConstructor.Pattern.OBJECT) {
                return PropertyPresence.ABSENT;
            }
            TypeDefParam tp = gen.findNamed(name);
            if (tp instanceof TypeDefParam.Named n) {
                return n.optional() ? PropertyPresence.OPTIONAL : PropertyPresence.REQUIRED;
            }
            for (TypeDefParam param : gen.parameters()) {
                if (param instanceof TypeDefParam.Constrained c && TypeSystemUtils.matches(c, name)) {
                    return PropertyPresence.OPTIONAL;
                }
            }
            TypeDef spread = gen.spreadParam();
            if (!(spread instanceof BottomType) && !spread.equals(system.bottomDef())) {
                return PropertyPresence.OPTIONAL;
            }
            return PropertyPresence.ABSENT;
        }
        if (raw instanceof NominalDef nom) {
            if (nom instanceof TopType || nom.attributes().contains(TypeAttribute.OBJECT)) {
                return PropertyPresence.OPTIONAL;
            }
            return PropertyPresence.ABSENT;
        }
        if (raw instanceof UnionType union) {
            if (union.members().isEmpty()) {
                return PropertyPresence.ABSENT;
            }
            boolean allRequired = true;
            boolean allAbsent = true;
            for (TypeDef member : union.members()) {
                PropertyPresence p = propertyPresenceDef(member, name);
                if (p != PropertyPresence.REQUIRED) {
                    allRequired = false;
                }
                if (p != PropertyPresence.ABSENT) {
                    allAbsent = false;
                }
            }
            if (allRequired) {
                return PropertyPresence.REQUIRED;
            }
            if (allAbsent) {
                return PropertyPresence.ABSENT;
            }
            return PropertyPresence.OPTIONAL;
        }
        if (raw instanceof IntersectionType inter) {
            boolean anyChecked = false;
            boolean anyRequired = false;
            for (TypeDef member : inter.members()) {
                if (member instanceof GenericTypeDef || member instanceof NominalDef) {
                    anyChecked = true;
                    PropertyPresence p = propertyPresenceDef(member, name);
                    if (p == PropertyPresence.ABSENT) {
                        return PropertyPresence.ABSENT;
                    }
                    if (p == PropertyPresence.REQUIRED) {
                        anyRequired = true;
                    }
                }
            }
            if (!anyChecked) {
                return PropertyPresence.ABSENT;
            }
            return anyRequired ? PropertyPresence.REQUIRED : PropertyPresence.OPTIONAL;
        }
        return PropertyPresence.ABSENT;
    }

    private TypeDef extractArrayIndexDef(TypeDef raw, long index) {
        if (raw instanceof BottomType || raw.equals(system.bottomDef())) {
            return system.bottomDef();
        }
        if (raw instanceof TopType) {
            return system.topDef();
        }
        if (raw instanceof UnionType union) {
            List<TypeDef> branches = new ArrayList<>();
            for (TypeDef member : union.members()) {
                TypeDef extracted = extractArrayIndexDef(member, index);
                if (!extracted.equals(system.bottomDef())) {
                    branches.add(extracted);
                }
            }
            return branches.isEmpty() ? system.bottomDef() : system.unionDef(branches.toArray(TypeDef[]::new));
        }
        if (raw instanceof IntersectionType intersection) {
            TypeDef result = null;
            for (TypeDef member : intersection.members()) {
                if (member instanceof GenericTypeDef || member instanceof NominalDef) {
                    TypeDef extracted = extractArrayIndexDef(member, index);
                    result = (result == null) ? extracted : system.intersectDef(result, extracted);
                }
            }
            return result != null ? result : system.bottomDef();
        }
        if (raw instanceof GenericTypeDef gen) {
            if (gen.pattern() == AbstractTypeSystemBuilder.PatternConstructor.Pattern.OBJECT) {
                return system.bottomDef();
            }
            ArrayShape shape = analyzeArrayDef(system, gen);
            if (shape.isFixed()) {
                int len = shape.prefix().size();
                long eff = index >= 0 ? index : len + index;
                if (eff < 0 || eff >= len) {
                    return system.bottomDef();
                }
                return shape.prefix().get((int) eff);
            }
            if (index >= 0 && index < shape.prefix().size()) {
                return shape.prefix().get((int) index);
            }
            if (index >= shape.prefix().size()) {
                return shape.rest();
            }
            return shape.unionAllDef(system);
        }
        if (raw instanceof NominalDef nom) {
            if (nom.attributes().contains(TypeAttribute.ARRAY)) {
                return system.topDef();
            }
            return system.bottomDef();
        }
        return system.bottomDef();
    }

    private TypeDef extractArraySliceDef(TypeDef raw, Long startOpt, Long endOpt, long step) {
        if (step == 0L) {
            return system.bottomDef();
        }
        if (raw instanceof BottomType || raw.equals(system.bottomDef())) {
            return system.bottomDef();
        }
        if (raw instanceof TopType) {
            return system.topDef();
        }
        if (raw instanceof UnionType union) {
            List<TypeDef> branches = new ArrayList<>();
            for (TypeDef member : union.members()) {
                TypeDef extracted = extractArraySliceDef(member, startOpt, endOpt, step);
                if (!extracted.equals(system.bottomDef())) {
                    branches.add(extracted);
                }
            }
            return branches.isEmpty() ? system.bottomDef() : system.unionDef(branches.toArray(TypeDef[]::new));
        }
        if (raw instanceof IntersectionType intersection) {
            TypeDef result = null;
            for (TypeDef member : intersection.members()) {
                if (member instanceof GenericTypeDef || member instanceof NominalDef) {
                    TypeDef extracted = extractArraySliceDef(member, startOpt, endOpt, step);
                    result = (result == null) ? extracted : system.intersectDef(result, extracted);
                }
            }
            return result != null ? result : system.bottomDef();
        }
        if (raw instanceof GenericTypeDef gen) {
            if (gen.pattern() == AbstractTypeSystemBuilder.PatternConstructor.Pattern.OBJECT) {
                return system.bottomDef();
            }
            ArrayShape shape = analyzeArrayDef(system, gen);
            if (shape.isFixed()) {
                int len = shape.prefix().size();
                if (len == 0) {
                    return system.bottomDef();
                }
                long defaultStart = step >= 0 ? 0L : (long) len - 1L;
                long defaultEnd = step >= 0 ? (long) len : -(long) len - 1L;
                long start = startOpt != null ? startOpt : defaultStart;
                long end = endOpt != null ? endOpt : defaultEnd;

                long nStart = start >= 0 ? start : len + start;
                long nEnd = end >= 0 ? end : len + end;

                long lower;
                long upper;
                if (step > 0) {
                    lower = Math.min(Math.max(nStart, 0L), len);
                    upper = Math.min(Math.max(nEnd, 0L), len);
                } else {
                    upper = Math.min(Math.max(nStart, -1L), len - 1L);
                    lower = Math.min(Math.max(nEnd, -1L), len - 1L);
                }

                List<TypeDef> elems = new ArrayList<>();
                if (step > 0) {
                    for (long i = lower; i < upper; i += step) {
                        elems.add(shape.prefix().get((int) i));
                    }
                } else {
                    for (long i = upper; i > lower; i += step) {
                        elems.add(shape.prefix().get((int) i));
                    }
                }
                return elems.isEmpty() ? system.bottomDef() : system.unionDef(elems.toArray(TypeDef[]::new));
            }
            return shape.unionAllDef(system);
        }
        if (raw instanceof NominalDef nom) {
            if (nom.attributes().contains(TypeAttribute.ARRAY)) {
                return system.topDef();
            }
            return system.bottomDef();
        }
        return system.bottomDef();
    }

    private void collectChildCandidates(TypeDef raw, List<Type> out) {
        if (raw instanceof TopType) {
            out.add(system.top());
        } else if (raw instanceof UnionType union) {
            for (TypeDef member : union.members()) {
                collectChildCandidates(member, out);
            }
        } else if (raw instanceof GenericTypeDef gen) {
            for (TypeDefParam param : gen.parameters()) {
                Type t = system.wrap(param.type());
                if (!t.isBottom()) {
                    out.add(t);
                }
            }
        } else {
            Type children = system.wrap(extractAllChildrenDef(raw));
            if (!children.isBottom()) {
                out.add(children);
            }
        }
    }

    private TypeDef extractAllChildrenDef(TypeDef raw) {
        if (raw instanceof TopType) {
            return system.topDef();
        }
        if (raw instanceof UnionType union) {
            List<TypeDef> branches = new ArrayList<>();
            for (TypeDef member : union.members()) {
                TypeDef extracted = extractAllChildrenDef(member);
                if (!extracted.equals(system.bottomDef())) {
                    branches.add(extracted);
                }
            }
            return branches.isEmpty() ? system.bottomDef() : system.unionDef(branches.toArray(TypeDef[]::new));
        }
        if (raw instanceof IntersectionType intersection) {
            TypeDef result = null;
            for (TypeDef member : intersection.members()) {
                if (member instanceof GenericTypeDef || member instanceof NominalDef) {
                    TypeDef extracted = extractAllChildrenDef(member);
                    result = (result == null) ? extracted : system.intersectDef(result, extracted);
                }
            }
            return result != null ? result : system.bottomDef();
        }
        if (raw instanceof GenericTypeDef gen) {
            if (gen.pattern() == AbstractTypeSystemBuilder.PatternConstructor.Pattern.OBJECT) {
                List<TypeDef> members = new ArrayList<>();
                for (TypeDefParam param : gen.parameters()) {
                    if (!param.type().equals(system.bottomDef())) {
                        members.add(param.type());
                    }
                }
                return members.isEmpty() ? system.bottomDef() : system.unionDef(members.toArray(TypeDef[]::new));
            }
            return analyzeArrayDef(system, gen).unionAllDef(system);
        }
        if (raw instanceof NominalDef nom) {
            if (nom.attributes().contains(TypeAttribute.OBJECT)
                    || nom.attributes().contains(TypeAttribute.ARRAY)) {
                return system.topDef();
            }
            return system.bottomDef();
        }
        return system.bottomDef();
    }

    private void collectDescendantsInto(TypeDef candidate, Set<TypeDef> visited) {
        if (candidate == null
                || candidate.equals(system.bottomDef())
                || candidate instanceof BottomType
                || !visited.add(candidate)) {
            return;
        }
        if (candidate instanceof TopType) {
            return;
        }
        if (candidate instanceof UnionType union) {
            for (TypeDef member : union.members()) {
                collectDescendantsInto(member, visited);
            }
        } else if (candidate instanceof IntersectionType intersection) {
            for (TypeDef member : intersection.members()) {
                if (member instanceof GenericTypeDef || member instanceof NominalDef) {
                    collectDescendantsInto(member, visited);
                }
            }
        } else if (candidate instanceof GenericTypeDef gen) {
            for (TypeDefParam param : gen.parameters()) {
                collectDescendantsInto(param.type(), visited);
            }
        } else if (candidate instanceof NominalDef nom) {
            if (nom.attributes().contains(TypeAttribute.OBJECT)
                    || nom.attributes().contains(TypeAttribute.ARRAY)) {
                visited.add(system.topDef());
            }
        }
    }

    private TypeDef closeDef(TypeDef raw) {
        if (raw instanceof UnionType u) {
            return system.unionDef(u.members().stream().map(this::closeDef).toArray(TypeDef[]::new));
        }
        if (raw instanceof GenericTypeDef g
                && g.pattern() == AbstractTypeSystemBuilder.PatternConstructor.Pattern.OBJECT) {
            List<TypeDefParam> params = new ArrayList<>();
            for (TypeDefParam tp : g.parameters()) {
                if (tp instanceof TypeDefParam.Spread) {
                    continue;
                }
                if (tp instanceof TypeDefParam.Named n) {
                    params.add(new TypeDefParam.Named(closeDef(n.type()), n.name(), n.optional()));
                } else if (tp instanceof TypeDefParam.Constrained c) {
                    params.add(new TypeDefParam.Constrained(closeDef(c.type()), c.constraint(), c.optional()));
                }
            }
            try {
                return g.template().constructor().construct(system, g.template(), params);
            } catch (RuntimeException e) {
                return raw;
            }
        }
        return raw;
    }

    private static Optional<String> extractLiteralValue(TypeDef candidate) {
        if (candidate instanceof StringConstraint sc && sc.operator() == ValueConstraint.Operator.EQ) {
            return Optional.of(sc.value());
        }
        if (candidate instanceof NumberConstraint nc && nc.operator() == ValueConstraint.Operator.EQ) {
            return Optional.of(nc.value().toPlainString());
        }
        if (candidate instanceof BooleanConstraint bc && bc.operator() == ValueConstraint.Operator.EQ) {
            return Optional.of(String.valueOf(bc.value()));
        }
        if (candidate instanceof SymbolType st) {
            return Optional.of(st.value());
        }
        if (candidate instanceof IntersectionType i) {
            for (TypeDef member : i.members()) {
                Optional<String> eq = extractLiteralValue(member);
                if (eq.isPresent()) {
                    return eq;
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<String> extractRegexPattern(TypeDef candidate) {
        if (candidate instanceof RegexConstraint rc && rc.operator() == ValueConstraint.Operator.MATCHES) {
            return Optional.of(rc.value());
        }
        if (candidate instanceof StringConstraint sc && sc.operator() == ValueConstraint.Operator.MATCHES) {
            return Optional.of(sc.value());
        }
        if (candidate instanceof IntersectionType i) {
            for (TypeDef member : i.members()) {
                Optional<String> regex = extractRegexPattern(member);
                if (regex.isPresent()) {
                    return regex;
                }
            }
        }
        return Optional.empty();
    }

    private record ArrayShape(List<TypeDef> prefix, TypeDef rest) {
        boolean isFixed() {
            return rest == null;
        }

        TypeDef unionAllDef(AbstractTypeSystem system) {
            List<TypeDef> parts = new ArrayList<>();
            for (TypeDef t : prefix) {
                if (!t.equals(system.bottomDef()) && !(t instanceof BottomType)) {
                    parts.add(t);
                }
            }
            if (rest != null && !rest.equals(system.bottomDef()) && !(rest instanceof BottomType)) {
                parts.add(rest);
            }
            return parts.isEmpty() ? system.bottomDef() : system.unionDef(parts.toArray(TypeDef[]::new));
        }
    }

    private static ArrayShape analyzeArrayDef(AbstractTypeSystem system, GenericTypeDef gen) {
        List<TypeDef> prefix = new ArrayList<>();
        TypeDef rest = null;
        for (TypeDefParam tp : gen.parameters()) {
            if (tp instanceof TypeDefParam.Positional pos) {
                if (pos.variadic()) {
                    rest = rest == null ? pos.type() : system.unionDef(rest, pos.type());
                } else {
                    prefix.add(pos.type());
                }
            } else if (tp instanceof TypeDefParam.Spread spread) {
                rest = rest == null ? spread.type() : system.unionDef(rest, spread.type());
            }
        }
        return new ArrayShape(prefix, rest);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof OwnedTypeDef that)) return false;
        return Objects.equals(system.rootSystem(), that.system.rootSystem())
                && Objects.equals(def, that.def);
    }

    @Override
    public int hashCode() {
        return Objects.hash(system.rootSystem(), def);
    }

    // --- Concrete Kind Subclasses ---

    public static sealed class Generic extends OwnedTypeDef implements Type.GenericType
            permits ObjectGeneric, ArrayGeneric {

        protected final GenericTypeDef genericDef;

        protected Generic(AbstractTypeSystem system, GenericTypeDef def) {
            super(system, def);
            this.genericDef = def;
        }

        @Override
        public Optional<Type.GenericType> asGeneric() {
            return Optional.of(this);
        }

        @Override
        public List<TypeParameter> genericParameters() {
            return genericDef.parameters().stream()
                    .map(tp -> {
                        Type type = system().wrap(tp.type());
                        return switch (tp) {
                            case TypeDefParam.Positional pos ->
                                    new TypeParameter.Positional(type, pos.index(), pos.variadic());
                            case TypeDefParam.Named n ->
                                    new TypeParameter.Named(type, n.name(), n.optional());
                            case TypeDefParam.Constrained c ->
                                    new TypeParameter.Constrained(
                                            type,
                                            c.constraint().keywordString(),
                                            c.constraint().valueString(),
                                            c.optional());
                            case TypeDefParam.Spread s -> new TypeParameter.Spread(type);
                        };
                    })
                    .collect(Collectors.toList());
        }

        @Override
        public Type.TemplateType template() {
            return (Type.TemplateType) system().wrap(genericDef.template());
        }
    }

    public static final class ObjectGeneric extends Generic implements Type.ObjectView {

        public ObjectGeneric(AbstractTypeSystem system, GenericTypeDef def) {
            super(system, def);
        }

        @Override
        public boolean isObject() {
            return true;
        }

        @Override
        public Optional<Type.ObjectView> asObject() {
            return Optional.of(this);
        }

        @Override
        public Optional<TypeParameter.Named> findNamed(String name) {
            TypeDefParam found = genericDef.findNamed(name);
            if (found instanceof TypeDefParam.Named n) {
                return Optional.of(new TypeParameter.Named(system().wrap(n.type()), n.name(), n.optional()));
            }
            return Optional.empty();
        }

        @Override
        public List<TypeParameter.Named> namedProperties() {
            List<TypeParameter.Named> out = new ArrayList<>();
            for (TypeDefParam tp : genericDef.parameters()) {
                if (tp instanceof TypeDefParam.Named n) {
                    out.add(new TypeParameter.Named(system().wrap(n.type()), n.name(), n.optional()));
                }
            }
            return out;
        }

        @Override
        public List<TypeParameter.Constrained> constrainedProperties() {
            List<TypeParameter.Constrained> out = new ArrayList<>();
            for (TypeDefParam tp : genericDef.parameters()) {
                if (tp instanceof TypeDefParam.Constrained c) {
                    out.add(new TypeParameter.Constrained(
                            system().wrap(c.type()),
                            c.constraint().keywordString(),
                            c.constraint().valueString(),
                            c.optional()));
                }
            }
            return out;
        }

        @Override
        public Type spreadType() {
            return system().wrap(genericDef.spreadParam());
        }
    }

    public static final class ArrayGeneric extends Generic implements Type.ArrayView {

        public ArrayGeneric(AbstractTypeSystem system, GenericTypeDef def) {
            super(system, def);
        }

        @Override
        public boolean isArray() {
            return true;
        }

        @Override
        public Optional<Type.ArrayView> asArray() {
            return Optional.of(this);
        }

        @Override
        public List<Type> prefixElements() {
            ArrayShape shape = analyzeArrayDef(system(), genericDef);
            return shape.prefix().stream().<Type>map(system()::wrap).toList();
        }

        @Override
        public Optional<Type> variadicElement() {
            ArrayShape shape = analyzeArrayDef(system(), genericDef);
            return shape.rest() == null ? Optional.empty() : Optional.of(system().wrap(shape.rest()));
        }

        @Override
        public Type elementUnion() {
            return system().wrap(analyzeArrayDef(system(), genericDef).unionAllDef(system()));
        }
    }

    public static final class Template extends OwnedTypeDef implements Type.TemplateType {

        private final dev.akre.covenant.types.TemplateType templateDef;

        public Template(AbstractTypeSystem system, dev.akre.covenant.types.TemplateType def) {
            super(system, def);
            this.templateDef = def;
        }

        @Override
        public Optional<Type.TemplateType> asTemplate() {
            return Optional.of(this);
        }

        @Override
        public Type.GenericType construct(List<TypeParameter> genericParameters) {
            List<TypeParameter> parameters = new ArrayList<>();
            int positionalIndex = 0;
            for (TypeParameter tp : genericParameters) {
                TypeParameter p = switch (tp) {
                    case TypeParameter.Positional pos ->
                            new TypeParameter.Positional(pos.type(), positionalIndex++, pos.variadic());
                    case TypeParameter.Named n ->
                            new TypeParameter.Named(n.type(), n.name(), n.optional());
                    case TypeParameter.Constrained c ->
                            new TypeParameter.Constrained(c.type(), c.keyword(), c.value(), c.optional());
                    case TypeParameter.Spread s -> new TypeParameter.Spread(s.type());
                };
                parameters.add(p);
            }
            OwnedTypeDef constructed = system().construct(templateDef.name(), parameters);
            if (constructed instanceof Type.GenericType gt) {
                return gt;
            }
            throw new TypeValidationException("Unexpected constructed type: " + constructed.repr());
        }
    }

    public static final class Function extends OwnedTypeDef implements Type.TypeFunction {

        public Function(AbstractTypeSystem system, ApplicableDef def) {
            super(system, def);
        }

        @Override
        public Optional<Type.TypeFunction> asFunction() {
            return Optional.of(this);
        }

        @Override
        public Type evaluate(Type... args) {
            return system().evaluate(this, args);
        }

        @Override
        public List<Type.TypeFunction.Overload> overloads(Type... args) {
            return system().overloads(this, args);
        }
    }

    /**
     * Represents {@code bottom}. Implements {@link Type.GenericType} solely so
     * {@link Type.TemplateType#construct} collapsing to bottom never raises {@link ClassCastException},
     * while {@link #asGeneric()}, {@link #asObject()}, and {@link #asArray()} all return empty.
     */
    public static final class Bottom extends OwnedTypeDef implements Type.GenericType {

        public Bottom(AbstractTypeSystem system, TypeDef def) {
            super(system, def);
        }

        @Override
        public List<TypeParameter> genericParameters() {
            return List.of();
        }

        @Override
        public Type.TemplateType template() {
            throw new UnsupportedOperationException("bottom type has no template");
        }
    }

    public static final class Value extends OwnedTypeDef {

        public Value(AbstractTypeSystem system, TypeDef def) {
            super(system, def);
        }
    }
}
