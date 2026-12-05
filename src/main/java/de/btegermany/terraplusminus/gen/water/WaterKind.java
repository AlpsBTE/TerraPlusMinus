package de.btegermany.terraplusminus.gen.water;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Locale;

public enum WaterKind {
    NONE,
    LAKE,
    RIVER,
    OSM;

    private static final WaterKind[] VALUES = values();

    public static @NonNull WaterKind fromOrdinal(int ordinal) {
        return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : NONE;
    }

    public boolean hasLevel() {
        return this == LAKE;
    }

    public static @Nullable WaterKind fromName(@Nullable String name) {
        if (name == null) return null;
        try {
            return valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
