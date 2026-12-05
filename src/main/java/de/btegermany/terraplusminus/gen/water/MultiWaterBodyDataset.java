package de.btegermany.terraplusminus.gen.water;

import de.btegermany.terraplusminus.gen.util.CoverageLoader;
import de.btegermany.terraplusminus.gen.util.PolygonRasterizer;
import lombok.NonNull;
import net.buildtheearth.terraminusminus.projection.GeographicProjection;
import net.buildtheearth.terraminusminus.projection.OutOfProjectionBoundsException;
import net.buildtheearth.terraminusminus.util.CornerBoundingBox2d;
import net.buildtheearth.terraminusminus.util.bvh.BVH;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class MultiWaterBodyDataset {
    public static final String KEY = "water_bodies";

    private final List<WaterBodyDataset> datasets;
    private final List<PolygonRasterizer> coverage;
    private final int osmRimRadius;
    private final int maxFallbackDepth;

    private MultiWaterBodyDataset(
            @NonNull List<WaterBodyDataset> datasets,
            @NonNull List<PolygonRasterizer> coverage,
            int osmRimRadius
    ) {
        this.datasets = List.copyOf(datasets);
        this.coverage = List.copyOf(coverage);
        this.osmRimRadius = osmRimRadius;
        this.maxFallbackDepth = datasets.stream()
                .mapToInt(dataset -> dataset.config().fallbackMaxDepth())
                .max().orElse(WaterBodyConfig.DEFAULT_FALLBACK_MAX_DEPTH);
    }

    public static @NonNull MultiWaterBodyDataset create(
            @NonNull WaterBodyConfig config,
            @NonNull GeographicProjection projection,
            @NonNull ComponentLogger logger
    ) {
        List<WaterBodyDataset> datasets = new ArrayList<>();
        List<PolygonRasterizer> coverage = new ArrayList<>();
        for (WaterBodyConfig.DatasetConfig datasetConfig : config.datasets()) {
            datasets.add(new WaterBodyDataset(datasetConfig, projection));
            logger.info("Water body dataset enabled: {} ({})", datasetConfig.id(), datasetConfig.path());
            if (!datasetConfig.replaceOsmWater()) continue;
            try {
                CoverageLoader.Coverage area = CoverageLoader.load(datasetConfig.coverageFile(), datasetConfig.bounds(), projection);
                if (area == null) continue;
                coverage.add(area.shape());
                logger.info("Water body dataset '{}' replaces OSM water next to its water bodies within its coverage ({})", datasetConfig.id(), area.source());
            } catch (IOException | RuntimeException e) {
                logger.warn("Water body dataset '{}': failed to load coverage, OSM water is not replaced: {}", datasetConfig.id(), e.getMessage());
            }
        }
        return new MultiWaterBodyDataset(datasets, coverage, config.osmRimRadius());
    }

    public CompletableFuture<@Nullable List<BVH<WaterPolygon>>> getAsync(@NonNull CornerBoundingBox2d boundsGeo) throws OutOfProjectionBoundsException {
        List<CompletableFuture<BVH<WaterPolygon>[]>> futures = new ArrayList<>();
        for (WaterBodyDataset dataset : this.datasets) {
            if (!dataset.config().bounds().intersects(boundsGeo)) continue;
            futures.add(dataset.getAsync(boundsGeo));
        }
        if (futures.isEmpty()) return CompletableFuture.completedFuture(null);

        return CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).thenApply(unused -> {
            List<BVH<WaterPolygon>> regions = new ArrayList<>();
            for (CompletableFuture<BVH<WaterPolygon>[]> future : futures) {
                BVH<WaterPolygon>[] datasetRegions = future.join();
                if (datasetRegions != null) regions.addAll(List.of(datasetRegions));
            }
            return regions.isEmpty() ? null : regions;
        });
    }

    public boolean isCovered(double x, double z) {
        for (PolygonRasterizer area : this.coverage) {
            if (area.contains(x, z)) return true;
        }
        return false;
    }

    public int osmRimRadius() {
        return this.coverage.isEmpty() ? 0 : this.osmRimRadius;
    }

    public int maxFallbackDepth() {
        return this.maxFallbackDepth;
    }

    public void invalidateCache() {
        this.datasets.forEach(WaterBodyDataset::invalidateCache);
    }
}
