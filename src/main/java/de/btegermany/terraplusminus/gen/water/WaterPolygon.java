package de.btegermany.terraplusminus.gen.water;

import de.btegermany.terraplusminus.gen.util.PolygonRasterizer;
import lombok.NonNull;
import net.buildtheearth.terraminusminus.dataset.geojson.geometry.MultiPolygon;
import net.buildtheearth.terraminusminus.util.bvh.Bounds2d;
import org.jspecify.annotations.Nullable;

import java.util.Comparator;

public final class WaterPolygon implements Bounds2d {
    public static final Comparator<WaterPolygon> PAINT_ORDER = Comparator
            .comparingDouble(WaterPolygon::datasetPriority).reversed()
            .thenComparing(WaterPolygon::id);

    private final String id;
    private final double datasetPriority;
    private final WaterKind kind;
    private final double surfaceElevation;
    private final int fallbackMaxDepth;
    private final PolygonRasterizer rasterizer;

    public WaterPolygon(
            @NonNull String id,
            double datasetPriority,
            @NonNull WaterKind kind,
            double surfaceElevation,
            int fallbackMaxDepth,
            @NonNull MultiPolygon projected
    ) {
        this.id = id;
        this.datasetPriority = datasetPriority;
        this.kind = kind;
        this.surfaceElevation = surfaceElevation;
        this.fallbackMaxDepth = fallbackMaxDepth;
        this.rasterizer = new PolygonRasterizer(projected);
    }

    public void fill(@Nullable WaterPolygon @NonNull [] grid, int gridSize, int gridBaseX, int gridBaseZ) {
        boolean[][] insideMask = this.rasterizer.insideMask(gridSize, gridBaseX, gridBaseZ);
        for (int x = 0; x < gridSize; x++) {
            for (int z = 0; z < gridSize; z++) {
                if (insideMask[x + 1][z + 1] && grid[x * gridSize + z] == null) {
                    grid[x * gridSize + z] = this;
                }
            }
        }
    }

    public @NonNull String id() {
        return this.id;
    }

    public double datasetPriority() {
        return this.datasetPriority;
    }

    public @NonNull WaterKind kind() {
        return this.kind;
    }

    public double surfaceElevation() {
        return this.surfaceElevation;
    }

    public int fallbackMaxDepth() {
        return this.fallbackMaxDepth;
    }

    @Override
    public double minX() {
        return this.rasterizer.minX();
    }

    @Override
    public double maxX() {
        return this.rasterizer.maxX();
    }

    @Override
    public double minZ() {
        return this.rasterizer.minZ();
    }

    @Override
    public double maxZ() {
        return this.rasterizer.maxZ();
    }
}
