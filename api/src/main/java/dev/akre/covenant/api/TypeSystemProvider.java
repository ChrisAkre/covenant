package dev.akre.covenant.api;

/**
 * Service Provider Interface (SPI) for Covenant type system engines.
 * <p>
 * Implementations are discovered via {@link java.util.ServiceLoader} by {@link TypeSystems},
 * allowing Java or native (e.g., FFI/Rust) backends to be swapped at runtime.
 */
public interface TypeSystemProvider {

    /**
     * @return a new empty {@link TypeSystemBuilder}.
     */
    TypeSystemBuilder builder();

    /**
     * @param base an existing {@link TypeSystem} whose definitions should be copied into the new builder.
     * @return a new {@link TypeSystemBuilder} seeded with {@code base}.
     */
    TypeSystemBuilder builder(TypeSystem base);

    /**
     * @return the shared standard JSON {@link TypeSystem}.
     */
    TypeSystem json();

    /**
     * @return the shared standard Java {@link TypeSystem}.
     */
    TypeSystem java();
}
