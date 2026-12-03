package dev.akre.covenant.api;

import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * Static entrypoint for discovering and instantiating Covenant {@link TypeSystem} engines
 * through the {@link TypeSystemProvider} SPI without depending on {@code covenant-core} classes.
 */
public final class TypeSystems {

    private static volatile TypeSystemProvider cachedProvider;

    private TypeSystems() {}

    /**
     * Resolves and caches the runtime {@link TypeSystemProvider} via {@link ServiceLoader}.
     *
     * @throws TypeSystemException if no provider is available on the classpath or module path.
     */
    public static TypeSystemProvider provider() {
        TypeSystemProvider current = cachedProvider;
        if (current != null) {
            return current;
        }
        synchronized (TypeSystems.class) {
            if (cachedProvider == null) {
                Optional<TypeSystemProvider> loaded =
                        ServiceLoader.load(TypeSystemProvider.class).findFirst();
                if (loaded.isEmpty()) {
                    loaded = ServiceLoader.load(
                                    TypeSystemProvider.class, TypeSystems.class.getClassLoader())
                            .findFirst();
                }
                cachedProvider = loaded.orElseThrow(() -> new TypeSystemException(
                        "No dev.akre.covenant.api.TypeSystemProvider found on classpath. "
                                + "Ensure a Covenant runtime implementation (such as typesystem-core) is available."));
            }
            return cachedProvider;
        }
    }

    /**
     * @return a new empty {@link TypeSystemBuilder}.
     */
    public static TypeSystemBuilder builder() {
        return provider().builder();
    }

    /**
     * @param base an existing {@link TypeSystem} to extend.
     * @return a new {@link TypeSystemBuilder} seeded with the definitions from {@code base}.
     */
    public static TypeSystemBuilder builder(TypeSystem base) {
        Objects.requireNonNull(base, "base type system must not be null");
        return provider().builder(base);
    }

    /**
     * @return the standard JSON {@link TypeSystem}.
     */
    public static TypeSystem json() {
        return provider().json();
    }

    /**
     * @return the standard Java {@link TypeSystem}.
     */
    public static TypeSystem java() {
        return provider().java();
    }
}
