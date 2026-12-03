package dev.akre.covenant.api;

/**
 * A scoped evaluation session backed by a parent {@link TypeSystem}.
 * <p>
 * Transient types constructed within a session may be reclaimed in bulk when {@link #close()}
 * is invoked, supporting arena-style native memory management as well as pure-JVM evaluation.
 */
public interface TypeSession extends TypeSystem, AutoCloseable {

    /**
     * @return the underlying parent {@link TypeSystem} that owns base atoms and aliases.
     */
    TypeSystem parent();

    @Override
    void close();
}
