package de.btegermany.terraplusminus.gen.road;

import de.btegermany.terraplusminus.gen.building.config.DatasetExtent;
import de.btegermany.terraplusminus.gen.structure.StructureSettings;
import de.btegermany.terraplusminus.gen.util.CoverageLoader;
import org.jspecify.annotations.NonNull;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

public record RoadSurfaceConfig(
        boolean enabled,
        @NonNull List<DatasetConfig> datasets,
        @NonNull List<RoadMaterialRule> materials,
        @NonNull StructureSettings structures
) {
    public static @NonNull RoadSurfaceConfig disabled() {
        return new RoadSurfaceConfig(false, List.of(), List.of(), StructureSettings.defaults());
    }

    public boolean isActive() {
        return this.enabled && !this.datasets.isEmpty() && !this.materials.isEmpty();
    }

    public record DatasetConfig(
            @NonNull String id,
            double priority,
            @NonNull DatasetExtent bounds,
            @NonNull Path path,
            double tileSizeDegrees,
            boolean replaceOsmRoads,
            @NonNull Set<String> keepOsmHighways
    ) {
        public @NonNull Path coverageFile() {
            return this.path.resolve(CoverageLoader.COVERAGE_FILE);
        }
    }
}
