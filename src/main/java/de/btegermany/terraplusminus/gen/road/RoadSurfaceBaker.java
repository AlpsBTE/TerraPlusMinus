package de.btegermany.terraplusminus.gen.road;

import de.btegermany.terraplusminus.gen.util.PolygonRasterizer;
import net.buildtheearth.terraminusminus.generator.CachedChunkData;
import net.buildtheearth.terraminusminus.generator.GeneratorDatasets;
import net.buildtheearth.terraminusminus.generator.data.IEarthDataBaker;
import net.buildtheearth.terraminusminus.projection.OutOfProjectionBoundsException;
import net.buildtheearth.terraminusminus.substitutes.BlockState;
import net.buildtheearth.terraminusminus.substitutes.ChunkPos;
import net.buildtheearth.terraminusminus.util.CornerBoundingBox2d;
import net.buildtheearth.terraminusminus.util.bvh.BVH;
import net.buildtheearth.terraminusminus.util.bvh.Bounds2d;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class RoadSurfaceBaker implements IEarthDataBaker<@Nullable List<BVH<RoadPolygon>>> {
    private static final int GAP_FILL_SAMPLES = 4;
    private static final float GAP_FILL_MIN_COVERAGE = 0.5f;

    private final MultiRoadSurfaceDataset dataset;

    public RoadSurfaceBaker(@NonNull MultiRoadSurfaceDataset dataset) {
        this.dataset = dataset;
    }

    @Override
    public CompletableFuture<@Nullable List<BVH<RoadPolygon>>> requestData(
            ChunkPos pos,
            GeneratorDatasets datasets,
            Bounds2d bounds,
            CornerBoundingBox2d boundsGeo
    ) throws OutOfProjectionBoundsException {
        return this.dataset.getAsync(boundsGeo);
    }

    @Override
    public void bake(ChunkPos pos, CachedChunkData.Builder builder, @Nullable List<BVH<RoadPolygon>> regions) {
        if (regions == null) return;

        int baseX = pos.getMinBlockX();
        int baseZ = pos.getMinBlockZ();
        Bounds2d chunkBounds = Bounds2d.of(baseX, baseX + 16, baseZ, baseZ + 16);

        List<RoadPolygon> polygons = new ArrayList<>();
        for (BVH<RoadPolygon> region : regions) {
            region.forEachIntersecting(chunkBounds, polygons::add);
        }
        if (polygons.isEmpty()) return;
        polygons.sort(RoadPolygon.PAINT_ORDER);

        RoadPolygon[] grid = paintGrid(polygons, baseX, baseZ);

        BlockState[] surfaceBlocks = builder.surfaceBlocks();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                RoadPolygon polygon = grid[x * 16 + z];
                if (polygon == null) continue;
                surfaceBlocks[x * 16 + z] = polygon.material().pick(baseX + x, baseZ + z);
            }
        }
    }

    static @Nullable RoadPolygon @NonNull [] paintGrid(@NonNull List<RoadPolygon> polygons, int baseX, int baseZ) {
        RoadPolygon[] grid = new RoadPolygon[16 * 16];
        for (RoadPolygon polygon : polygons) {
            polygon.fill(grid, 16, baseX, baseZ);
        }
        fillGaps(grid, polygons, baseX, baseZ);
        return grid;
    }

    private static void fillGaps(@Nullable RoadPolygon @NonNull [] grid, @NonNull List<RoadPolygon> polygons, int baseX, int baseZ) {
        int polygonCount = polygons.size();
        float[][] polygonCoverage = null;
        float[] unionCoverage = new float[16];
        List<double[]> columnCrossings = new ArrayList<>(polygonCount);
        double windowStart = baseZ + 0.5d;
        float weight = 1.0f / GAP_FILL_SAMPLES;

        for (int x = 0; x < 16; x++) {
            boolean hasEmpty = false;
            for (int z = 0; z < 16 && !hasEmpty; z++) hasEmpty = grid[x * 16 + z] == null;
            if (!hasEmpty) continue;

            if (polygonCoverage == null) polygonCoverage = new float[polygonCount][16];
            for (float[] coverage : polygonCoverage) Arrays.fill(coverage, 0.0f);
            Arrays.fill(unionCoverage, 0.0f);

            for (int sample = 0; sample < GAP_FILL_SAMPLES; sample++) {
                double sampleX = baseX + x + (sample + 0.5d) / GAP_FILL_SAMPLES;
                columnCrossings.clear();
                for (int i = 0; i < polygonCount; i++) {
                    double[] crossings = polygons.get(i).crossings(sampleX);
                    if (crossings.length == 0) continue;
                    PolygonRasterizer.addSpanCoverage(polygonCoverage[i], crossings, windowStart, weight);
                    columnCrossings.add(crossings);
                }
                if (columnCrossings.size() == 1) {
                    PolygonRasterizer.addSpanCoverage(unionCoverage, columnCrossings.getFirst(), windowStart, weight);
                } else if (!columnCrossings.isEmpty()) {
                    PolygonRasterizer.addSpanCoverage(unionCoverage, PolygonRasterizer.unionSpans(columnCrossings), windowStart, weight);
                }
            }

            for (int z = 0; z < 16; z++) {
                if (grid[x * 16 + z] != null || unionCoverage[z] <= GAP_FILL_MIN_COVERAGE) continue;
                RoadPolygon best = null;
                float bestCoverage = 0.0f;
                for (int i = 0; i < polygonCount; i++) {
                    // strictly greater: on ties, the polygon painted on top wins
                    if (!(polygonCoverage[i][z] > bestCoverage)) continue;
                    bestCoverage = polygonCoverage[i][z];
                    best = polygons.get(i);
                }
                grid[x * 16 + z] = best;
            }
        }
    }
}
