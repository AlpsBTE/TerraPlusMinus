package de.btegermany.terraplusminus.gen.water;

import net.buildtheearth.terraminusminus.dataset.IScalarDataset;
import net.buildtheearth.terraminusminus.generator.CachedChunkData;
import net.buildtheearth.terraminusminus.generator.GeneratorDatasets;
import net.buildtheearth.terraminusminus.generator.data.IEarthDataBaker;
import net.buildtheearth.terraminusminus.projection.OutOfProjectionBoundsException;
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

import static net.buildtheearth.terraminusminus.generator.CachedChunkData.WATERDEPTH_DEFAULT;
import static net.buildtheearth.terraminusminus.generator.CachedChunkData.WATERDEPTH_TYPE_MASK;
import static net.buildtheearth.terraminusminus.generator.CachedChunkData.WATERDEPTH_TYPE_OCEAN;
import static net.buildtheearth.terraminusminus.generator.CachedChunkData.WATERDEPTH_TYPE_WATER;
import static net.daporkchop.lib.common.math.PMath.floorI;

/**
 * Generates lakes and rivers from water body datasets. Must run after Terra--'s heights and OSM bakers.
 * <ul>
 *     <li>Lakes get a flat surface at the polygon's elevation and their bed from the {@value #BED_DATASET_KEY}
 *     dataset, falling back to a bed that deepens away from the shore.</li>
 *     <li>Rivers are carved like Terra-- carves OSM water, only with the dataset's outline.</li>
 * </ul>
 * Within a dataset's coverage, OSM water next to its water bodies is removed, so their outline is the dataset's.
 */
public final class WaterBaker implements IEarthDataBaker<WaterBaker.@Nullable Input> {
    public static final String BED_DATASET_KEY = "water_bed";

    private static final int CHAMFER_STRAIGHT = 3;
    private static final int CHAMFER_DIAGONAL = 4;
    private static final int INFINITE = Integer.MAX_VALUE / 2;

    private final MultiWaterBodyDataset dataset;
    // margin around the chunk within which shore and water distances must be exact
    private final int margin;

    public WaterBaker(@NonNull MultiWaterBodyDataset dataset) {
        this.dataset = dataset;
        this.margin = Math.max(dataset.maxFallbackDepth() + 1, dataset.osmRimRadius());
    }

    public record Input(@NonNull List<BVH<WaterPolygon>> regions, double @Nullable [] bed) {
    }

    @Override
    public CompletableFuture<@Nullable Input> requestData(
            ChunkPos pos,
            GeneratorDatasets datasets,
            Bounds2d bounds,
            CornerBoundingBox2d boundsGeo
    ) throws OutOfProjectionBoundsException {
        CornerBoundingBox2d expandedBoundsGeo = boundsGeo;
        try {
            expandedBoundsGeo = bounds.expand(this.margin)
                    .toCornerBB(datasets.projection(), false)
                    .toGeo();
        } catch (OutOfProjectionBoundsException ignored) {
            // near projection boundaries we fall back to the unexpanded bounds
        }

        IScalarDataset bedDataset = datasets.getCustom(BED_DATASET_KEY, null);
        return this.dataset.getAsync(expandedBoundsGeo).thenCompose(regions -> {
            if (regions == null) return CompletableFuture.completedFuture(null);
            if (bedDataset == null) return CompletableFuture.completedFuture(new Input(regions, null));
            try {
                return bedDataset.getAsync(boundsGeo, 16, 16).thenApply(bed -> new Input(regions, bed));
            } catch (OutOfProjectionBoundsException e) {
                return CompletableFuture.completedFuture(new Input(regions, null));
            }
        });
    }

    @Override
    public void bake(ChunkPos pos, CachedChunkData.Builder builder, @Nullable Input input) {
        if (input == null) return;

        final int m = this.margin;
        final int gridSize = 16 + 2 * m;
        final int gridBaseX = pos.getMinBlockX() - m;
        final int gridBaseZ = pos.getMinBlockZ() - m;
        Bounds2d gridBounds = Bounds2d.of(gridBaseX, gridBaseX + gridSize, gridBaseZ, gridBaseZ + gridSize);

        List<WaterPolygon> polygons = new ArrayList<>();
        for (BVH<WaterPolygon> region : input.regions()) {
            region.forEachIntersecting(gridBounds, polygons::add);
        }
        if (polygons.isEmpty()) return; // no dataset water nearby
        polygons.sort(WaterPolygon.PAINT_ORDER);

        WaterPolygon[] grid = new WaterPolygon[gridSize * gridSize];
        for (WaterPolygon polygon : polygons) {
            polygon.fill(grid, gridSize, gridBaseX, gridBaseZ);
        }
        grid = fillSeams(grid, gridSize);

        boolean[] wet = new boolean[grid.length];
        boolean anyWet = false;
        for (int i = 0; i < grid.length; i++) {
            wet[i] = grid[i] != null;
            anyWet |= wet[i];
        }
        if (!anyWet) return;

        int[] distanceToShore = distanceTransform(wet, false, gridSize, CHAMFER_STRAIGHT, CHAMFER_DIAGONAL); // for water cells
        int[] stepsToShore = distanceTransform(wet, false, gridSize, 1, INFINITE); // for river cells
        int[] distanceToWater = distanceTransform(wet, true, gridSize, CHAMFER_STRAIGHT, CHAMFER_DIAGONAL); // for dry cells
        int rimRadius = this.dataset.osmRimRadius();
        double[] bed = input.bed();

        byte[] waterDepths = builder.waterDepth();
        int[] groundOverride = null;
        byte[] kinds = new byte[16 * 16];
        boolean anyChange = false;

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int i = x * 16 + z;
                int cell = (x + m) * gridSize + (z + m);
                int depthType = waterDepths[i] & WATERDEPTH_TYPE_MASK;
                if (depthType == WATERDEPTH_TYPE_OCEAN) continue;

                int dem = builder.surfaceHeight(x, z);
                WaterPolygon polygon = grid[cell];

                if (polygon != null && !polygon.kind().hasLevel()) {
                    // the column keeps its own height, the water lies below it (CachedChunkData's water depth)
                    int depth = riverDepth(stepsToShore[cell], polygon.fallbackMaxDepth());
                    waterDepths[i] = encodeWaterDepth(depth);
                    if (depth > 0) kinds[i] = (byte) polygon.kind().ordinal(); // the ledge is dry ground
                    anyChange = true;
                    continue;
                }

                if (polygon != null) {
                    int waterY = floorI(polygon.surfaceElevation());
                    int bedY;
                    double measured = bed != null ? bed[i] : Double.NaN;
                    if (!Double.isNaN(measured)) bedY = Math.min(floorI(measured), waterY - 1);
                    else {
                        int shoreDistance = Math.max(1, toBlocks(distanceToShore[cell]));
                        bedY = waterY - Math.min(polygon.fallbackMaxDepth(), shoreDistance);
                        bedY = Math.min(bedY, Math.min(dem, waterY) - 1);
                    }

                    int depth = waterY - bedY;
                    builder.surfaceHeight(x, z, waterY + 1);
                    waterDepths[i] = encodeWaterDepth(Math.min(depth, BakedWater.MAX_NATIVE_DEPTH));
                    if (depth > BakedWater.MAX_NATIVE_DEPTH) {
                        if (groundOverride == null) {
                            groundOverride = new int[16 * 16];
                            Arrays.fill(groundOverride, BakedWater.NO_OVERRIDE);
                        }
                        groundOverride[i] = bedY;
                    }
                    kinds[i] = (byte) polygon.kind().ordinal();
                    anyChange = true;
                    continue;
                }

                if (depthType == WATERDEPTH_TYPE_WATER) {
                    boolean replaced = toBlocks(distanceToWater[cell]) <= rimRadius && this.dataset.isCovered(gridBaseX + x + m + 0.5d, gridBaseZ + z + m + 0.5d);
                    if (!replaced) continue;
                    waterDepths[i] = (byte) WATERDEPTH_DEFAULT;
                    anyChange = true;
                }

                int damY = damHeight(grid, gridSize, x + m, z + m);
                if (damY <= dem) continue;
                builder.surfaceHeight(x, z, damY);
                anyChange = true;
            }
        }

        if (!anyChange) return;
        builder.putCustom(BakedWater.KEY, new BakedWater(groundOverride, kinds));
    }

    static WaterPolygon @NonNull [] fillSeams(WaterPolygon @NonNull [] grid, int gridSize) {
        WaterPolygon[] filled = null;
        for (int ex = 1; ex + 1 < gridSize; ex++) {
            for (int ez = 1; ez + 1 < gridSize; ez++) {
                int i = ex * gridSize + ez;
                if (grid[i] != null) continue;

                WaterPolygon west = grid[i - gridSize];
                WaterPolygon east = grid[i + gridSize];
                WaterPolygon north = grid[i - 1];
                WaterPolygon south = grid[i + 1];
                WaterPolygon fill = null;
                if (west != null && east != null) fill = lower(west, east);
                if (north != null && south != null) fill = lower(fill, lower(north, south));
                if (fill == null) continue;
                if (filled == null) filled = grid.clone();

                filled[i] = fill;
            }
        }
        return filled != null ? filled : grid;
    }

    private static @Nullable WaterPolygon lower(@Nullable WaterPolygon a, @Nullable WaterPolygon b) {
        if (a == null) return b;
        if (b == null) return a;
        // water without a level follows the terrain, so it never puts water above the ground -> counts as lowest
        if (!a.kind().hasLevel()) return a;
        if (!b.kind().hasLevel()) return b;
        return b.surfaceElevation() < a.surfaceElevation() ? b : a;
    }

    static int riverDepth(int stepsToShore, int maxDepth) {
        return Math.min(stepsToShore - 1, maxDepth);
    }

    private static int damHeight(WaterPolygon[] grid, int gridSize, int ex, int ez) {
        int damY = Integer.MIN_VALUE;
        damY = Math.max(damY, surfaceAt(grid, gridSize, ex - 1, ez));
        damY = Math.max(damY, surfaceAt(grid, gridSize, ex + 1, ez));
        damY = Math.max(damY, surfaceAt(grid, gridSize, ex, ez - 1));
        damY = Math.max(damY, surfaceAt(grid, gridSize, ex, ez + 1));
        return damY;
    }

    private static int surfaceAt(WaterPolygon[] grid, int gridSize, int ex, int ez) {
        if (ex < 0 || ez < 0 || ex >= gridSize || ez >= gridSize) return Integer.MIN_VALUE;
        WaterPolygon polygon = grid[ex * gridSize + ez];
        return polygon != null && polygon.kind().hasLevel() ? floorI(polygon.surfaceElevation()) : Integer.MIN_VALUE;
    }

    private static byte encodeWaterDepth(int depth) {
        return (byte) (Math.clamp(depth + 32, 0, 0x3F) | WATERDEPTH_TYPE_WATER);
    }

    private static int toBlocks(int chamferDistance) {
        return chamferDistance >= INFINITE ? Integer.MAX_VALUE : (chamferDistance + 1) / CHAMFER_STRAIGHT;
    }

    /**
     * For every cell, the distance to the nearest cell where {@code mask == source}: {@code (1, INFINITE)} gives
     * Manhattan distance in blocks, {@code (3, 4)} approximate Euclidean distance in thirds of a block.
     * Distances near the grid border may be overestimated.
     */
    static int @NonNull [] distanceTransform(boolean @NonNull [] mask, boolean source, int size, int straight, int diagonal) {
        int[] distance = new int[size * size];
        for (int i = 0; i < distance.length; i++) {
            distance[i] = mask[i] == source ? 0 : INFINITE;
        }
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                int i = x * size + z;
                int d = distance[i];
                if (x > 0) {
                    d = Math.min(d, distance[i - size] + straight);
                    if (z > 0) d = Math.min(d, distance[i - size - 1] + diagonal);
                    if (z + 1 < size) d = Math.min(d, distance[i - size + 1] + diagonal);
                }
                if (z > 0) d = Math.min(d, distance[i - 1] + straight);
                distance[i] = d;
            }
        }
        for (int x = size - 1; x >= 0; x--) {
            for (int z = size - 1; z >= 0; z--) {
                int i = x * size + z;
                int d = distance[i];
                if (x + 1 < size) {
                    d = Math.min(d, distance[i + size] + straight);
                    if (z + 1 < size) d = Math.min(d, distance[i + size + 1] + diagonal);
                    if (z > 0) d = Math.min(d, distance[i + size - 1] + diagonal);
                }
                if (z + 1 < size) d = Math.min(d, distance[i + 1] + straight);
                distance[i] = d;
            }
        }
        return distance;
    }
}
