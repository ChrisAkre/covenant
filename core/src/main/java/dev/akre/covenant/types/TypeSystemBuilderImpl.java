package dev.akre.covenant.types;

import java.util.List;
import java.util.Map;

/**
 * Fluent builder for creating a TypeEngine.
 */
public class TypeSystemBuilderImpl extends AbstractTypeSystemBuilder<TypeSystemBuilderImpl, TypeEngine> {

    public TypeSystemBuilderImpl() {
        super(Map.of(), List.of(RegexConstraint.parser(), LengthConstraint.parser(), BooleanConstraint.parser(), NumberConstraint.parser(), StringConstraint.parser()), DefaultTypeEngine::new);
    }

    public TypeSystemBuilderImpl(TypeEngine base) {
        super(base.typeDefs(), base.parser().constraintParsers(), DefaultTypeEngine::new);
    }

    @Override
    protected TypeSystemBuilderImpl self() {
        return this;
    }
}
