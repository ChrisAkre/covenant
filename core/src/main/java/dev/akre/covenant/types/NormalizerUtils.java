package dev.akre.covenant.types;

import static java.util.function.Predicate.not;

import java.util.*;
import java.util.function.*;
import java.util.stream.Collector;
import java.util.stream.Collectors;

public class NormalizerUtils {
    public static Collector<TypeDef, ?, TypeDef> intersectionCollector(AbstractTypeSystem system) {
        return Rewriter.rewriteCollector(
                resolveBounds(
                        system,
                        resolveComplementBounds(
                                (t1, t2) -> t1.satisfiesOther(system, t2),
                                flattenIntersections(system, (t1, t2) -> t1.prune(system, t2)),
                                (t1, t2) -> t1.graft(system, t2),
                                (pos, neg) -> isDisjoint(system, pos, neg.inner()) ? Set.of(pos) : null),
                        system.bottomDef(),
                        system.topDef()),
                system.bottomDef(),
                checkBoundedExhaustion(
                        system, TypeSystemUtils.wrap(system, (sys, members) -> new IntersectionType(members))));
    }

    private static Function<LinkedHashSet<TypeDef>, TypeDef> checkBoundedExhaustion(
            AbstractTypeSystem system, Function<Collection<TypeDef>, TypeDef> wrap) {
        return result -> {
            if (result.isEmpty() || result.contains(system.bottomDef())) {
                return system.bottomDef();
            }

            List<NominalDef> activeNominals = collectActiveNominals(result);
            if (activeNominals.isEmpty()) {
                if (system.topDef() instanceof NominalDef topNominal) {
                    Set<NominalDef> universe = system.concreteDescendants(topNominal);
                    if (!universe.isEmpty() && allExcluded(system, universe, result, topNominal)) {
                        return system.bottomDef();
                    }
                }
                return wrap.apply(result);
            }

            for (NominalDef nominal : activeNominals) {
                if (nominal.attributes().contains(dev.akre.covenant.api.TypeAttribute.ABSTRACT)
                        && !(nominal instanceof BottomType)) {
                    Set<NominalDef> descendants = system.concreteDescendants(nominal);
                    if (!descendants.isEmpty() && allExcluded(system, descendants, result, nominal)) {
                        return system.bottomDef();
                    }
                }

                for (Set<TypeDef> domain : collectEffectiveDomains(system, nominal)) {
                    List<TypeDef> survivors = domain.stream()
                            .filter(candidate -> !isExcluded(system, candidate, result, nominal))
                            .toList();
                    if (survivors.isEmpty()) {
                        return system.bottomDef();
                    }
                    if (survivors.size() == 1 && result.size() > 1) {
                        TypeDef only = survivors.getFirst();
                        if (!isImpliedBy(system, result, only)) {
                            return system.intersectDef(wrap.apply(result), only);
                        }
                    }
                }
            }

            return wrap.apply(result);
        };
    }

    private static List<NominalDef> collectActiveNominals(Collection<TypeDef> result) {
        List<NominalDef> nominals = new ArrayList<>();
        for (TypeDef member : result) {
            if (member instanceof NominalDef n) {
                nominals.add(n);
            } else if (member instanceof GenericTypeDef g) {
                nominals.add(g.template());
            }
        }
        return nominals;
    }

    private static List<Set<TypeDef>> collectEffectiveDomains(AbstractTypeSystem system, NominalDef nominal) {
        List<Set<TypeDef>> domains = new ArrayList<>();
        collectEffectiveDomains(system, nominal, new HashSet<>(), domains);
        return domains;
    }

    private static void collectEffectiveDomains(
            AbstractTypeSystem system, NominalDef nominal, Set<String> visited, List<Set<TypeDef>> domains) {
        if (!visited.add(nominal.name())) {
            return;
        }
        if (!nominal.domain().isEmpty()) {
            domains.add(nominal.domain());
        }
        for (TypeDef parent : nominal.parents(system)) {
            if (parent instanceof NominalDef parentNominal) {
                collectEffectiveDomains(system, parentNominal, visited, domains);
            }
        }
    }

    private static boolean allExcluded(
            AbstractTypeSystem system,
            Collection<? extends TypeDef> candidates,
            Collection<TypeDef> conjuncts,
            NominalDef owner) {
        for (TypeDef candidate : candidates) {
            if (!isExcluded(system, candidate, conjuncts, owner)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isExcluded(
            AbstractTypeSystem system, TypeDef candidate, Collection<TypeDef> conjuncts, NominalDef owner) {
        for (TypeDef conjunct : conjuncts) {
            if (conjunct.equals(owner)) {
                continue;
            }
            if (conjunct instanceof NegationType(TypeDef inner)) {
                if (TypeSystemUtils.intersectionStream(candidate)
                        .anyMatch(leaf -> leaf.equals(inner) || leaf.satisfiesOther(system, inner))) {
                    return true;
                }
            } else if (isDisjoint(system, candidate, conjunct)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isImpliedBy(AbstractTypeSystem system, Collection<TypeDef> conjuncts, TypeDef target) {
        return TypeSystemUtils.intersectionStream(target)
                .allMatch(leaf -> conjuncts.stream().anyMatch(c -> c.equals(leaf) || c.satisfiesOther(system, leaf)));
    }

    public static Collector<TypeDef, ?, TypeDef> unionCollector(AbstractTypeSystem system) {
        return Rewriter.rewriteCollector(
                resolveBounds(
                        system,
                        resolveComplementBounds(
                                (t1, t2) -> isSatisfiedByOther(system, t1, t2),
                                flattenUnions(system, (t1, t2) -> t1.graft(system, t2)),
                                (t1, t2) -> t1.prune(system, t2),
                                (pos, neg) -> isDisjoint(system, pos, neg.inner()) ? Set.of(neg) : null),
                        system.topDef(),
                        system.bottomDef()),
                system.topDef(),
                TypeSystemUtils.wrap(system, (sys, members) -> new UnionType(members)));
    }

    public static BinaryOperator<TypeDef> cartesianProduct(
            BinaryOperator<TypeDef> operation, TypeDef uncollectable, Collector<TypeDef, ?, TypeDef> collector) {
        return (self, other) -> TypeSystemUtils.unionStream(self)
                .flatMap(t1 -> TypeSystemUtils.unionStream(other).map(t2 -> operation.apply(t1, t2)))
                .filter(not(uncollectable::equals))
                .collect(collector);
    }

    public static BiFunction<TypeDef, TypeDef, Collection<TypeDef>> resolveComplementBounds(
            BiPredicate<TypeDef, TypeDef> subsumptionCheck,
            BiFunction<TypeDef, TypeDef, Collection<TypeDef>> operator,
            BiFunction<TypeDef, TypeDef, Collection<TypeDef>> inverseOperator) {
        return resolveComplementBounds(subsumptionCheck, operator, inverseOperator, (pos, neg) -> null);
    }

    public static BiFunction<TypeDef, TypeDef, Collection<TypeDef>> resolveComplementBounds(
            BiPredicate<TypeDef, TypeDef> subsumptionCheck,
            BiFunction<TypeDef, TypeDef, Collection<TypeDef>> operator,
            BiFunction<TypeDef, TypeDef, Collection<TypeDef>> inverseOperator,
            BiFunction<TypeDef, NegationType, Collection<TypeDef>> complementReducer) {
        return (self, other) -> {
            if (self instanceof NegationType(TypeDef inner) && other instanceof NegationType(TypeDef otherInner)) {
                return subsumptionCheck.test(inner, otherInner)
                        ? Set.of(other)
                        : subsumptionCheck.test(otherInner, inner)
                                ? Set.of(self)
                                : Optional.ofNullable(inverseOperator.apply(inner, otherInner))
                                        .map(r -> r.stream()
                                                .<TypeDef>map(NegationType::new)
                                                .collect(Collectors.toSet()))
                                        .orElse(null);
            } else if (self instanceof NegationType neg) {
                return subsumptionCheck.test(other, neg.inner()) ? Set.of() : complementReducer.apply(other, neg);
            } else if (other instanceof NegationType neg) {
                return subsumptionCheck.test(self, neg.inner()) ? Set.of() : complementReducer.apply(self, neg);
            } else if (subsumptionCheck.test(self, other)) {
                return Set.of(self);
            } else if (subsumptionCheck.test(other, self)) {
                return Set.of(other);
            } else {
                return operator.apply(self, other);
            }
        };
    }

    private static boolean isDisjoint(AbstractTypeSystem system, TypeDef a, TypeDef b) {
        if (a instanceof IntersectionType(Set<TypeDef> members)) {
            return members.stream().anyMatch(m -> isDisjoint(system, m, b));
        }
        if (b instanceof IntersectionType(Set<TypeDef> members)) {
            return members.stream().anyMatch(m -> isDisjoint(system, a, m));
        }
        if (a instanceof ContainerDef || b instanceof ContainerDef) {
            return false;
        }
        Collection<TypeDef> res = a.prune(system, b);
        if (res == null) {
            res = b.prune(system, a);
        }
        return res != null && (res.isEmpty() || (res.size() == 1 && res.contains(system.bottomDef())));
    }

    public static boolean isSatisfiedByOther(AbstractTypeSystem system, TypeDef self, TypeDef other) {
        return other.satisfiesOther(system, self);
    }

    public static Set<TypeDef> greatestLowerBounds(AbstractTypeSystem system, TypeDef self, TypeDef other) {
        return TypeSystemUtils.unionStream(system.typesDef().values().stream()
                        .filter(t -> t.satisfiesOther(system, self) &&
                                t.satisfiesOther(system, other) &&
                                !system.satisfies(t, system.bottomDef()))
                        .flatMap(TypeSystemUtils::unionStream)
                        .collect(unionCollector(system)))
                .collect(Collectors.toSet());
    }

    public static BiFunction<TypeDef, TypeDef, Collection<TypeDef>> resolveBounds(
            AbstractTypeSystem system,
            BiFunction<TypeDef, TypeDef, Collection<TypeDef>> operator,
            TypeDef uncollectable,
            TypeDef identity) {
        return (self, other) -> {
            if (self.equals(uncollectable) || other.equals(uncollectable)) {
                return Set.of(); // Triggers the poison pill, collapsing the branch
            }
            if (self.equals(identity)) {
                return Set.of(other); // Absorbs identity, keeping the other
            }
            if (other.equals(identity)) {
                return Set.of(self); // Absorbs identity, keeping the other
            }
            return operator.apply(self, other);
        };
    }

    // Renamed to reflect AST node flattening
    public static BiFunction<TypeDef, TypeDef, Collection<TypeDef>> flattenUnions(
            AbstractTypeSystem system, BiFunction<TypeDef, TypeDef, Collection<TypeDef>> operator) {
        return (self, other) -> {
            if (self instanceof UnionType(Set<TypeDef> members)) {
                return other instanceof UnionType(Set<TypeDef> otherMembers)
                        ? TypeSystemUtils.concat(members, otherMembers)
                        : null;
            } else if (self instanceof IntersectionType || other instanceof IntersectionType) {
                return null;
            }
            Collection<TypeDef> res = operator.apply(self, other);
            return res != null ? res : operator.apply(other, self);
        };
    }

    // Renamed to reflect AST node flattening
    public static BiFunction<TypeDef, TypeDef, Collection<TypeDef>> flattenIntersections(
            AbstractTypeSystem system, BiFunction<TypeDef, TypeDef, Collection<TypeDef>> operator) {
        return (self, other) -> {
            if (self instanceof UnionType && other instanceof UnionType) {
                return null;
            }
            if (self instanceof IntersectionType(Set<TypeDef> members)
                    && other instanceof IntersectionType(Set<TypeDef> otherMembers)) {
                return TypeSystemUtils.concat(members, otherMembers);
            }
            Collection<TypeDef> res = operator.apply(self, other);
            return res != null ? res : operator.apply(other, self);
        };
    }

    static class Rewriter {
        public static <T, R> Collector<T, LinkedHashSet<T>, R> rewriteCollector(
                BiFunction<T, T, Collection<T>> operator, T uncollectable, Function<LinkedHashSet<T>, R> finalizer) {

            BiConsumer<LinkedHashSet<T>, T> accumulator = rewriteAccumulator(operator, uncollectable);
            return Collector.of(LinkedHashSet::new, accumulator, rewriteCombiner(accumulator), finalizer);
        }

        private static <T> BinaryOperator<LinkedHashSet<T>> rewriteCombiner(
                BiConsumer<LinkedHashSet<T>, T> accumulator) {
            return (self, other) -> {
                other.forEach(t -> accumulator.accept(self, t));
                return self;
            };
        }

        private static <T> BiConsumer<LinkedHashSet<T>, T> rewriteAccumulator(
                BiFunction<T, T, Collection<T>> operator, T uncollectable) {
            return (LinkedHashSet<T> stable, T t) -> {
                if (stable.contains(uncollectable)) return;

                Queue<T> unstable = new ArrayDeque<>(List.of(t));

                while (!unstable.isEmpty()) {
                    T current = unstable.poll();
                    boolean reduced = false;

                    for (T s : stable) {
                        Collection<T> result = operator.apply(current, s);
                        if (result != null) {
                            stable.remove(s);

                            if (result.isEmpty()) {
                                stable.clear();
                                stable.add(uncollectable);
                                return;
                            }

                            unstable.addAll(result);
                            reduced = true;
                            break;
                        }
                    }

                    if (!reduced) {
                        stable.add(current);
                    }
                }
            };
        }
    }
}
