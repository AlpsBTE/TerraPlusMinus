package de.btegermany.terraplusminus.gen.structure;

import net.buildtheearth.terraminusminus.generator.CachedChunkData;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * The structures of one chunk, per column ({@code x * 16 + z}), as baked into {@link CachedChunkData}.
 * Columns without structures are {@code null}.
 */
public record BakedStructures(@Nullable StructureElement @NonNull [] @Nullable [] columns) {
    public static final String KEY = "terraplusminus:structures";

    public static @Nullable BakedStructures of(@NonNull CachedChunkData data) {
        return data.getCustom(KEY, null) instanceof BakedStructures baked ? baked : null;
    }

    public @Nullable StructureElement @Nullable [] at(int x, int z) {
        return this.columns[x * 16 + z];
    }

    public boolean has(int x, int z) {
        StructureElement[] elements = this.columns[x * 16 + z];
        return elements != null && elements.length > 0;
    }

    /**
     * The real-world height of the highest walkable block that the structures of a column put above the terrain
     * (a bridge deck or a roof), or {@link Integer#MIN_VALUE} if there is none.
     *
     * @param groundHeight the column's terrain height (real-world metres)
     * @param waterHeight  the column's water surface height (real-world metres), at least the terrain height
     */
    public int walkableTopHeight(int x, int z, int groundHeight, int waterHeight) {
        StructureElement[] elements = this.columns[x * 16 + z];
        if (elements == null) return Integer.MIN_VALUE;
        int top = Integer.MIN_VALUE;
        for (StructureElement element : elements) {
            top = Math.max(top, StructurePlacer.walkableTop(element, groundHeight, waterHeight));
        }
        return top;
    }
}
