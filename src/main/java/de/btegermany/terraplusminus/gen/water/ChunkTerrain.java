package de.btegermany.terraplusminus.gen.water;

import lombok.NonNull;
import net.buildtheearth.terraminusminus.generator.CachedChunkData;
import org.jspecify.annotations.Nullable;

/**
 * Reads the terrain of a chunk, taking the baked {@link BakedWater water body data} into account.
 */
public final class ChunkTerrain {
    private final CachedChunkData data;
    private final int @Nullable [] groundOverride;
    private final byte @Nullable [] kinds;

    public ChunkTerrain(@NonNull CachedChunkData data) {
        this.data = data;
        BakedWater water = data.getCustom(BakedWater.KEY, null) instanceof BakedWater baked ? baked : null;
        this.groundOverride = water != null ? water.ground() : null;
        this.kinds = water != null ? water.kinds() : null;
    }

    public @NonNull CachedChunkData data() {
        return this.data;
    }

    public int groundHeight(int x, int z) {
        if (this.groundOverride != null) {
            int ground = this.groundOverride[x * 16 + z];
            if (ground != BakedWater.NO_OVERRIDE) return ground;
        }
        return this.data.groundHeight(x, z);
    }

    public boolean hasGroundOverride() {
        return this.groundOverride != null;
    }

    public int waterDepth(int x, int z) {
        return Math.max(0, this.data.waterHeight(x, z) - this.groundHeight(x, z));
    }

    public @NonNull WaterKind waterKind(int x, int z) {
        if (this.kinds != null) {
            WaterKind kind = WaterKind.fromOrdinal(this.kinds[x * 16 + z]);
            if (kind != WaterKind.NONE) return kind;
        }
        return this.waterDepth(x, z) > 0 ? WaterKind.OSM : WaterKind.NONE;
    }
}
