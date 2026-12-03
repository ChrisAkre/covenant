package dev.akre.covenant.types;

import dev.akre.covenant.api.TypeSystem;
import dev.akre.covenant.api.TypeSystemBuilder;
import dev.akre.covenant.api.TypeSystemProvider;
import dev.akre.covenant.api.TypeValidationException;

/**
 * Default pure-JVM {@link TypeSystemProvider} loaded via {@link java.util.ServiceLoader}.
 */
public final class DefaultTypeSystemProvider implements TypeSystemProvider {

    @Override
    public TypeSystemBuilder builder() {
        return new TypeSystemBuilderImpl();
    }

    @Override
    public TypeSystemBuilder builder(TypeSystem base) {
        if (base instanceof AbstractTypeSystem ats) {
            return new TypeSystemBuilderImpl(ats);
        }
        throw new TypeValidationException("Unsupported TypeSystem implementation: " + base);
    }

    @Override
    public TypeSystem json() {
        return JsonTypeSystem.INSTANCE;
    }

    @Override
    public TypeSystem java() {
        return JavaTypeSystem.INSTANCE;
    }
}
