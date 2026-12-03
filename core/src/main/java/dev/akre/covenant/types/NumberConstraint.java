package dev.akre.covenant.types;

import dev.akre.covenant.api.TypeAttribute;
import dev.akre.covenant.types.parser.Parser;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Objects;
import java.util.Set;

public record NumberConstraint(Operator operator, BigDecimal value) implements ValueConstraint {

    @Override
    public String keywordString() {
        return operator.symbol;
    }

    @Override
    public String valueString() {
        return value.toPlainString();
    }

    public static Parser<TypeExpr> parser() {
        return input -> {
            if (input.head().type() == Parser.TokenType.IDENTIFIER) {
                Operator op = Operator.fromSymbol(input.head().value());
                if (op != null && op != Operator.MATCHES && op != Operator.NOT_MATCHES) {
                    Parser.InputState tail = input.tail();
                    if (tail.head().type() == Parser.TokenType.INT_LITERAL || tail.head().type() == Parser.TokenType.FLOAT_LITERAL) {
                        return new Parser.Success<>(new TypeExpr.ConstraintExpr(new NumberConstraint(op, new BigDecimal(tail.head().value()))), tail.tail());
                    }
                }
            }
            return new Parser.Failure<>("Not a number constraint", input);
        };
    }

    @Override
    public Collection<TypeDef> prune(AbstractTypeSystem system, TypeDef def) {
        if (def instanceof NominalDef nominal && hasIntegerSemantics(system, nominal)) {
            return pruneAgainstInteger(nominal);
        }
        if (!(def instanceof NumberConstraint other)) return null;
        if (this.equals(other)) return Set.of(this);

        if (this.satisfiesOther(system, other)) return Set.of(this);

        if (this.operator.isDisjoint(other.operator, this.value, other.value)) {
            return Set.of();
        }

        if (this.value.compareTo(other.value) == 0) {
            if ((this.operator == Operator.GTE && other.operator == Operator.LTE)
                    || (this.operator == Operator.LTE && other.operator == Operator.GTE)) {
                return Set.of(new NumberConstraint(Operator.EQ, this.value));
            }
            if ((this.operator == Operator.GTE && other.operator == Operator.NEQ)
                    || (this.operator == Operator.NEQ && other.operator == Operator.GTE)) {
                return Set.of(new NumberConstraint(Operator.GT, this.value));
            }
            if ((this.operator == Operator.LTE && other.operator == Operator.NEQ)
                    || (this.operator == Operator.NEQ && other.operator == Operator.LTE)) {
                return Set.of(new NumberConstraint(Operator.LT, this.value));
            }
        }

        return null;
    }

    private Collection<TypeDef> pruneAgainstInteger(NominalDef nominal) {
        return switch (operator) {
            case EQ -> isIntegral(value) ? null : Set.of();
            case NEQ -> isIntegral(value) ? null : Set.of(nominal);
            case GT -> {
                BigDecimal tightened = value.setScale(0, RoundingMode.FLOOR).add(BigDecimal.ONE);
                yield Set.of(nominal, new NumberConstraint(Operator.GTE, tightened));
            }
            case GTE -> {
                if (isIntegral(value)) {
                    yield null;
                }
                BigDecimal tightened = value.setScale(0, RoundingMode.CEILING);
                yield Set.of(nominal, new NumberConstraint(Operator.GTE, tightened));
            }
            case LT -> {
                BigDecimal tightened = value.setScale(0, RoundingMode.CEILING).subtract(BigDecimal.ONE);
                yield Set.of(nominal, new NumberConstraint(Operator.LTE, tightened));
            }
            case LTE -> {
                if (isIntegral(value)) {
                    yield null;
                }
                BigDecimal tightened = value.setScale(0, RoundingMode.FLOOR);
                yield Set.of(nominal, new NumberConstraint(Operator.LTE, tightened));
            }
            default -> null;
        };
    }

    private static boolean isIntegral(BigDecimal value) {
        return value.remainder(BigDecimal.ONE).signum() == 0;
    }

    private static boolean hasIntegerSemantics(AbstractTypeSystem system, NominalDef nominal) {
        if (nominal.attributes().contains(TypeAttribute.INTEGER_SEMANTICS)) {
            return true;
        }
        return nominal.parents(system).stream()
                .anyMatch(p -> p instanceof NominalDef pn && hasIntegerSemantics(system, pn));
    }

    @Override
    public Collection<TypeDef> graft(AbstractTypeSystem system, TypeDef def) {
        if (!(def instanceof NumberConstraint other)) return null;
        if (this.equals(other)) return Set.of(this);

        if (this.satisfiesOther(system, other)) return Set.of(other);

        return null;
    }

    @Override
    public Collection<TypeDef> invert(AbstractTypeSystem system) {
        Operator invOp =
                switch (operator) {
                    case EQ -> Operator.NEQ;
                    case NEQ -> Operator.EQ;
                    case GT -> Operator.LTE;
                    case GTE -> Operator.LT;
                    case LT -> Operator.GTE;
                    case LTE -> Operator.GT;
                    default -> throw new UnsupportedOperationException("Cannot invert " + operator);
                };
        return Set.of(new NumberConstraint(invOp, value));
    }

    @Override
    public boolean satisfiesOther(AbstractTypeSystem system, TypeDef other) {
        if (!(other instanceof NumberConstraint nc)) {
            return system.find("Number")
                    .map(base -> system.satisfies(((OwnedTypeDef) base).def(), other))
                    .orElse(false);
        }
        return this.operator.satisfies(nc.operator(), this.value, nc.value());
    }

    @Override
    public String repr() {
        return operator.symbol + " " + value.toPlainString();
    }

    @Override
    public String toString() {
        return repr();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof NumberConstraint that)) return false;
        return operator == that.operator && Objects.equals(value, that.value);
    }
}
