package de.btegermany.terraplusminus.gen.structure;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Locale;

/**
 * The kinds of structures a surface dataset can describe with an axis (see {@code tools/STRUCTURES.md}).
 */
public enum StructureType {
    /** A deck that floats at the axis height. The terrain below stays untouched. */
    BRIDGE,
    /** A space carved below the terrain, with a roof wherever the terrain does not close it. */
    TUNNEL,
    /** Like a tunnel, but usually at ground level: the roof makes it, the sides stay open. */
    GALLERY;

    /** Whether the structure has a carved space and a roof (tunnels and galleries). */
    public boolean isCovered() {
        return this != BRIDGE;
    }

    /** The name used in configs and datasets ({@code bridge}, {@code tunnel}, {@code gallery}). */
    public @NonNull String configName() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    public static @Nullable StructureType fromName(@Nullable String name) {
        if (name == null || name.isBlank()) return null;
        try {
            return valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
