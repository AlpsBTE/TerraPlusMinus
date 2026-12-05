package de.btegermany.terraplusminus.gen.surface;

import de.btegermany.terraplusminus.gen.water.ChunkTerrain;
import lombok.NonNull;
import net.buildtheearth.terraminusminus.generator.CachedChunkData;
import org.jspecify.annotations.Nullable;

import java.util.function.BiFunction;

import static net.buildtheearth.terraminusminus.substitutes.ChunkPos.blockToCube;
import static net.buildtheearth.terraminusminus.substitutes.ChunkPos.cubeToMinBlock;

/**
 * A lazily loaded 3x3 chunk data neighborhood around a center chunk.
 * This makes slope computation near chunk borders as accurate as in the chunk interior.
 * Where the loader returns {@code null}, the nearest border column of the center chunk is used instead.
 */
public class ChunkNeighborhood implements Slope.HeightField {
    private static final int SIZE = 3;

    private final int centerChunkX;
    private final int centerChunkZ;
    private final BiFunction<Integer, Integer, CachedChunkData> chunkLoader;
    private final ChunkTerrain[][] chunks = new ChunkTerrain[SIZE][SIZE];
    private final boolean[][] missing = new boolean[SIZE][SIZE];

    public ChunkNeighborhood(int centerChunkX, int centerChunkZ, @NonNull ChunkTerrain centerChunk,
                             @NonNull BiFunction<Integer, Integer, @Nullable CachedChunkData> chunkLoader) {
        this.centerChunkX = centerChunkX;
        this.centerChunkZ = centerChunkZ;
        this.chunkLoader = chunkLoader;
        this.chunks[1][1] = centerChunk;
    }

    /**
     * The real-world height of the water surface of any column of the neighborhood, or {@link Integer#MIN_VALUE} if
     * the column is dry. Unloadable chunks use the nearest column of the center chunk, like {@link #height}.
     */
    public int waterSurface(int blockX, int blockZ) {
        int chunkX = blockToCube(blockX);
        int chunkZ = blockToCube(blockZ);
        ChunkTerrain chunk = this.loaded(chunkX, chunkZ);
        if (chunk == null) {
            chunk = this.chunks[1][1];
            chunkX = this.centerChunkX;
            chunkZ = this.centerChunkZ;
        }
        int localX = Math.clamp(blockX - cubeToMinBlock(chunkX), 0, 15);
        int localZ = Math.clamp(blockZ - cubeToMinBlock(chunkZ), 0, 15);
        int depth = chunk.waterDepth(localX, localZ);
        return depth > 0 ? chunk.groundHeight(localX, localZ) + depth : Integer.MIN_VALUE;
    }

    /** The terrain of a chunk of the neighborhood, or {@code null} if it cannot be loaded. */
    private @Nullable ChunkTerrain loaded(int chunkX, int chunkZ) {
        int indexX = chunkX - this.centerChunkX + 1;
        int indexZ = chunkZ - this.centerChunkZ + 1;
        if (indexX < 0 || indexX >= SIZE || indexZ < 0 || indexZ >= SIZE) {
            throw new IndexOutOfBoundsException("chunk " + chunkX + "/" + chunkZ + " is outside of the 3x3 chunk neighborhood around chunk " + this.centerChunkX + "/" + this.centerChunkZ);
        }
        ChunkTerrain chunk = this.chunks[indexX][indexZ];
        if (chunk == null && !this.missing[indexX][indexZ]) {
            CachedChunkData data = this.chunkLoader.apply(chunkX, chunkZ);
            chunk = data != null ? new ChunkTerrain(data) : null;
            this.chunks[indexX][indexZ] = chunk;
            this.missing[indexX][indexZ] = chunk == null;
        }
        return chunk;
    }

    @Override
    public int height(int blockX, int blockZ) {
        int chunkX = blockToCube(blockX);
        int chunkZ = blockToCube(blockZ);
        ChunkTerrain chunk = this.loaded(chunkX, chunkZ);
        if (chunk == null) { // not loadable: the nearest column of the center chunk
            int localX = Math.clamp(blockX - cubeToMinBlock(this.centerChunkX), 0, 15);
            int localZ = Math.clamp(blockZ - cubeToMinBlock(this.centerChunkZ), 0, 15);
            return this.chunks[1][1].groundHeight(localX, localZ);
        }
        return chunk.groundHeight(blockX - cubeToMinBlock(chunkX), blockZ - cubeToMinBlock(chunkZ));
    }
}
