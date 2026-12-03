package dev.akre.covenant.types;

import dev.akre.covenant.api.TypeSession;
import dev.akre.covenant.api.TypeSystem;
import dev.akre.covenant.api.TypeSystemException;
import dev.akre.covenant.types.parser.Parser;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pure-JVM {@link TypeSession} implementation delegating to a parent {@link AbstractTypeSystem}
 * while enforcing explicit session lifetime boundaries on {@link #close()}.
 */
final class DefaultTypeSession implements TypeSession, AbstractTypeSystem {

    private final AbstractTypeSystem parent;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    DefaultTypeSession(AbstractTypeSystem parent) {
        this.parent = parent;
    }

    private void ensureOpen() {
        if (closed.get()) {
            throw new TypeSystemException("TypeSession has already been closed");
        }
    }

    @Override
    public TypeSystem parent() {
        return parent;
    }

    @Override
    public AbstractTypeSystem rootSystem() {
        return parent.rootSystem();
    }

    @Override
    public Map<String, TypeDef> typesDef() {
        ensureOpen();
        return parent.typesDef();
    }

    @Override
    public List<Parser<TypeExpr>> customConstraints() {
        ensureOpen();
        return parent.customConstraints();
    }

    @Override
    public Set<NominalDef> concreteDescendants(NominalDef nominal) {
        ensureOpen();
        return parent.concreteDescendants(nominal);
    }

    @Override
    public TypeDef topDef() {
        ensureOpen();
        return parent.topDef();
    }

    @Override
    public TypeDef bottomDef() {
        ensureOpen();
        return parent.bottomDef();
    }

    @Override
    public TypeDef nilDef() {
        ensureOpen();
        return parent.nilDef();
    }

    @Override
    public TypeParser parser() {
        ensureOpen();
        return parent.parser();
    }

    @Override
    public void close() {
        closed.set(true);
    }
}
