package dev.akre.covenant.api;

/**
 * Presence classification of a named property on an object type.
 */
public enum PropertyPresence {
    /** Property is explicitly declared and non-optional. */
    REQUIRED,
    /** Property is optional, or may be satisfied via a constrained pattern or open spread. */
    OPTIONAL,
    /** Property is guaranteed not to be present on the object type. */
    ABSENT
}
