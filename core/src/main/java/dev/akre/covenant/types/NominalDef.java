package dev.akre.covenant.types;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

public sealed interface NominalDef extends TypeDef permits AtomType, TopType, BottomType, TemplateType {

    String name();

    Set<String> parentNames();

    NominalDef withAttribute(dev.akre.covenant.api.TypeAttribute attribute);

    default Set<TypeDef> domain() {
        return Set.of();
    }

    default Set<TypeDef> parents(AbstractTypeSystem system) {
        return parentNames().stream()
                .map(system::find)
                .flatMap(Optional::stream)
                .map(t -> ((OwnedTypeDef) t).def())
                .collect(Collectors.toUnmodifiableSet());
    }

    // Nominal types do not compose unless one is an abstract closed-domain partition
    @Override
    default Collection<TypeDef> prune(AbstractTypeSystem system, TypeDef other) {
        if (this.satisfiesOther(system, other)) {
            return Set.of(this);
        } else if (other.satisfiesOther(system, this)) {
            return Set.of(other);
        } else if (other instanceof NominalDef otherNominal) {
            if (this.attributes().contains(dev.akre.covenant.api.TypeAttribute.ABSTRACT) && !this.domain().isEmpty()) {
                return Set.of(expandClosedAbstract(system, this, otherNominal));
            }
            if (otherNominal.attributes().contains(dev.akre.covenant.api.TypeAttribute.ABSTRACT)
                    && !otherNominal.domain().isEmpty()) {
                return Set.of(expandClosedAbstract(system, otherNominal, this));
            }
            return Set.of(system.unionDef(NormalizerUtils.greatestLowerBounds(system, this, other).toArray(new TypeDef[0])));
        }
        return null;
    }

    private static TypeDef expandClosedAbstract(
            AbstractTypeSystem system, NominalDef abstractDomain, NominalDef other) {
        Set<TypeDef> domainParents = abstractDomain.parents(system);
        TypeDef[] branches = abstractDomain.domain().stream()
                .map(member -> {
                    List<TypeDef> parts = new ArrayList<>(domainParents.size() + 2);
                    parts.add(other);
                    parts.addAll(domainParents);
                    parts.add(member);
                    return system.intersectDef(parts.toArray(TypeDef[]::new));
                })
                .toArray(TypeDef[]::new);
        return system.unionDef(branches);
    }

    @Override
    default Collection<TypeDef> graft(AbstractTypeSystem system, TypeDef other) {
        if (other.satisfiesOther(system, this)) {
            return Set.of(this);
        } else if (this.satisfiesOther(system, other)) {
            return Set.of(other);
        } else {
            return null;
        }
    }

    @Override
    default Set<TypeDef> invert(AbstractTypeSystem system) {
        if (attributes().contains(dev.akre.covenant.api.TypeAttribute.ABSTRACT)) {
            if (!domain().isEmpty()) {
                List<TypeDef> unionBranches = new ArrayList<>();
                for (TypeDef parent : parents(system)) {
                    unionBranches.add(system.negateDef(parent));
                }
                TypeDef negatedDomain = domain().stream()
                        .map(system::negateDef)
                        .reduce(system::intersectDef)
                        .orElseGet(system::topDef);
                unionBranches.add(negatedDomain);
                return Set.of(system.unionDef(unionBranches.toArray(TypeDef[]::new)));
            }

            TypeDef[] negatedChildren = system.typesDef().values().stream()
                    .filter(t -> t instanceof NominalDef n && n.parentNames().contains(name()))
                    .map(system::negateDef)
                    .toArray(TypeDef[]::new);

            if (negatedChildren.length > 0) {
                return Set.of(system.intersectDef(negatedChildren));
            }
        }
        return null;
    }

    @Override
    default boolean satisfiesOther(AbstractTypeSystem system, TypeDef other) {
        return other instanceof NominalDef n
                && (Objects.equals(this.name(), n.name())
                        || parents(system).stream()
                                .anyMatch(p -> p instanceof NominalDef pn && pn.satisfiesOther(system, n)));
    }
}
