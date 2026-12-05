package de.btegermany.terraplusminus.gen;

import net.buildtheearth.terraminusminus.generator.CachedChunkData;
import net.buildtheearth.terraminusminus.generator.ChunkDataLoader;
import net.buildtheearth.terraminusminus.generator.GeneratorDatasets;
import net.buildtheearth.terraminusminus.generator.IEarthAsyncPipelineStep;
import net.buildtheearth.terraminusminus.generator.data.IEarthDataBaker;
import net.buildtheearth.terraminusminus.substitutes.ChunkPos;
import org.jspecify.annotations.NonNull;

import java.util.concurrent.CompletableFuture;

public final class IsolatedChunkDataLoader extends ChunkDataLoader {
    public IsolatedChunkDataLoader(@NonNull GeneratorDatasets datasets, @NonNull IEarthDataBaker<?>[] bakers) {
        super(datasets, bakers);
    }

    @Override
    @SuppressWarnings("deprecation") // the public constructor is deprecated only in favour of the shared builder
    public CompletableFuture<CachedChunkData> load(@NonNull ChunkPos pos) {
        return IEarthAsyncPipelineStep.getFuture(pos, this.datasets, this.bakers, CachedChunkData.Builder::new);
    }
}
