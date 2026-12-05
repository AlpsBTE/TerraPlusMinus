package de.btegermany.terraplusminus.gen.road;

import de.btegermany.terraplusminus.gen.util.CoverageLoader;
import de.btegermany.terraplusminus.gen.util.PolygonRasterizer;
import net.buildtheearth.terraminusminus.projection.GeographicProjection;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.jspecify.annotations.NonNull;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class RoadCoverage {
    private final List<Area> areas;

    private RoadCoverage(@NonNull List<Area> areas) {
        this.areas = List.copyOf(areas);
    }

    public boolean isEmpty() {
        return this.areas.isEmpty();
    }

    public @NonNull List<Area> areas() {
        return this.areas;
    }

    public static @NonNull RoadCoverage load(
            @NonNull List<RoadSurfaceConfig.DatasetConfig> datasets,
            @NonNull GeographicProjection projection,
            @NonNull ComponentLogger logger
    ) {
        List<Area> areas = new ArrayList<>();
        for (RoadSurfaceConfig.DatasetConfig dataset : datasets) {
            if (!dataset.replaceOsmRoads()) continue;
            try {
                CoverageLoader.Coverage coverage = CoverageLoader.load(dataset.coverageFile(), dataset.bounds(), projection);
                if (coverage == null) continue;
                areas.add(new Area(dataset.id(), coverage.shape(), dataset.keepOsmHighways()));
                logger.info("Road surface dataset '{}' replaces OSM roads within its coverage ({})", dataset.id(), coverage.source());
            } catch (IOException | RuntimeException e) {
                logger.warn("Road surface dataset '{}': failed to load coverage, OSM roads are not replaced: {}", dataset.id(), e.getMessage());
            }
        }
        return new RoadCoverage(areas);
    }

    public record Area(@NonNull String datasetId, @NonNull PolygonRasterizer shape, @NonNull Set<String> keepOsmHighways) {
    }
}
