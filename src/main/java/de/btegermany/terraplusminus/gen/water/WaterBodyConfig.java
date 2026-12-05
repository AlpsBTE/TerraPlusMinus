package de.btegermany.terraplusminus.gen.water;

import de.btegermany.terraplusminus.gen.building.config.DatasetExtent;
import de.btegermany.terraplusminus.gen.util.CoverageLoader;
import org.jspecify.annotations.NonNull;

import java.nio.file.Path;
import java.util.List;

public record WaterBodyConfig(
        boolean enabled,
        int osmRimRadius,
        @NonNull List<DatasetConfig> datasets
) {
    public static final int DEFAULT_OSM_RIM_RADIUS = 12;
    public static final int DEFAULT_FALLBACK_MAX_DEPTH = 6;

    public static @NonNull WaterBodyConfig disabled() {
        return new WaterBodyConfig(false, DEFAULT_OSM_RIM_RADIUS, List.of());
    }

    public boolean isActive() {
        return this.enabled && !this.datasets.isEmpty();
    }

    public record DatasetConfig(
            @NonNull String id,
            double priority,
            @NonNull DatasetExtent bounds,
            @NonNull Path path,
            double tileSizeDegrees,
            int fallbackMaxDepth,
            boolean replaceOsmWater
    ) {
        public @NonNull Path coverageFile() {
            return this.path.resolve(CoverageLoader.COVERAGE_FILE);
        }
    }
}
