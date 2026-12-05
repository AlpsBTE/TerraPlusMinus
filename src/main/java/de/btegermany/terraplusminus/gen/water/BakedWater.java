package de.btegermany.terraplusminus.gen.water;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

public record BakedWater(int @Nullable [] ground, byte @NonNull [] kinds) {
    public static final String KEY = "terraplusminus:water";
    public static final int NO_OVERRIDE = Integer.MIN_VALUE;
    public static final int MAX_NATIVE_DEPTH = 31;
}
