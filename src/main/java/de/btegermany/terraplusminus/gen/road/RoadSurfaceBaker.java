package de.btegermany.terraplusminus.gen.road;

import de.btegermany.terraplusminus.gen.structure.BakedStructures;
import de.btegermany.terraplusminus.gen.structure.StructureAxis;
import de.btegermany.terraplusminus.gen.structure.StructureElement;
import de.btegermany.terraplusminus.gen.structure.StructureSettings;
import de.btegermany.terraplusminus.gen.structure.StructureType;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Paints the road surface polygons on the ground ({@code surfaceBlocks}) and bakes the polygons that are the surface
 * of a structure (bridge, tunnel, gallery) into {@link BakedStructures}, which the generator builds after the terrain.
 */
public final class RoadSurfaceBaker implements IEarthDataBaker<@Nullable List<BVH<RoadPolygon>>> {
    private static final int GAP_FILL_SAMPLES = 4;
    private static final float GAP_FILL_MIN_COVERAGE = 0.5f;
    // two bridge decks of the same column closer than this (blocks) are the same deck from overlapping data
    private static final int SAME_DECK_DISTANCE = 3;

    private final MultiRoadSurfaceDataset dataset;
    private final StructureSettings structures;

    public RoadSurfaceBaker(@NonNull MultiRoadSurfaceDataset dataset, @NonNull StructureSettings structures) {
        this.dataset = dataset;
        this.structures = structures;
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

        List<RoadPolygon> ground = new ArrayList<>();
        Map<String, List<RoadPolygon>> structureGroups = new LinkedHashMap<>(); // per axis, in paint order
        for (RoadPolygon polygon : polygons) {
            StructureAxis axis = polygon.axis();
            if (axis == null) {
                ground.add(polygon);
            } else {
                structureGroups.computeIfAbsent(axis.type() + ":" + axis.id(), unused -> new ArrayList<>()).add(polygon);
            }
        }

        if (!ground.isEmpty()) {
            RoadPolygon[] grid = paintGrid(ground, baseX, baseZ);
            BlockState[] surfaceBlocks = builder.surfaceBlocks();
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    RoadPolygon polygon = grid[x * 16 + z];
                    if (polygon == null) continue;
                    surfaceBlocks[x * 16 + z] = polygon.material().pick(baseX + x, baseZ + z);
                }
            }
        }

        if (!structureGroups.isEmpty()) {
            BakedStructures baked = this.bakeStructures(structureGroups, baseX, baseZ);
            if (baked != null) builder.putCustom(BakedStructures.KEY, baked);
        }
    }

    /**
     * Every axis gets its own grid, so structures above each other (a bridge over a tunnel, stacked decks) all keep
     * their columns. Seams between the structure surfaces are filled afterwards, across all axes, in columns that
     * no structure covers yet.
     */
    private @Nullable BakedStructures bakeStructures(@NonNull Map<String, List<RoadPolygon>> groups, int baseX, int baseZ) {
        List<List<StructureElement>> columns = new ArrayList<>(16 * 16);
        for (int i = 0; i < 16 * 16; i++) columns.add(null);
        RoadPolygon[] anyStructure = new RoadPolygon[16 * 16];
        List<RoadPolygon> all = new ArrayList<>();

        for (List<RoadPolygon> group : groups.values()) {
            RoadPolygon[] grid = new RoadPolygon[16 * 16];
            for (RoadPolygon polygon : group) polygon.fill(grid, 16, baseX, baseZ);
            for (int i = 0; i < grid.length; i++) {
                if (grid[i] == null) continue;
                this.addElement(columns, i, grid[i], baseX, baseZ);
                if (anyStructure[i] == null) anyStructure[i] = grid[i];
            }
            all.addAll(group);
        }

        boolean[] covered = new boolean[anyStructure.length];
        for (int i = 0; i < covered.length; i++) covered[i] = anyStructure[i] != null;
        all.sort(RoadPolygon.PAINT_ORDER);
        fillGaps(anyStructure, all, baseX, baseZ);
        for (int i = 0; i < anyStructure.length; i++) {
            if (!covered[i] && anyStructure[i] != null) this.addElement(columns, i, anyStructure[i], baseX, baseZ);
        }

        StructureElement[][] baked = new StructureElement[16 * 16][];
        boolean any = false;
        for (int i = 0; i < baked.length; i++) {
            List<StructureElement> elements = columns.get(i);
            if (elements == null) continue;
            baked[i] = deduplicate(elements);
            any = true;
        }
        return any ? new BakedStructures(baked) : null;
    }

    private void addElement(List<List<StructureElement>> columns, int index, RoadPolygon polygon, int baseX, int baseZ) {
        int blockX = baseX + index / 16;
        int blockZ = baseZ + index % 16;
        StructureElement element = this.element(polygon, blockX, blockZ);
        if (element == null) return;
        List<StructureElement> elements = columns.get(index);
        if (elements == null) {
            elements = new ArrayList<>(2);
            columns.set(index, elements);
        }
        elements.add(element);
    }

    private @Nullable StructureElement element(@NonNull RoadPolygon polygon, int blockX, int blockZ) {
        StructureAxis axis = polygon.axis();
        if (axis == null) return null;
        double height = axis.heightAt(blockX + 0.5d, blockZ + 0.5d);
        if (!Double.isFinite(height)) return null;
        int floorY = (int) Math.floor(height);
        BlockState top = polygon.material().pick(blockX, blockZ);
        StructureType type = axis.type();
        if (type == StructureType.BRIDGE) {
            StructureSettings.Bridge bridge = this.structures.bridge();
            return new StructureElement(type, floorY, 0, bridge.deckThickness(), bridge.minAirGap(),
                    top, bridge.deckBlock(), bridge.deckBlock(), polygon.datasetPriority());
        }
        StructureSettings.Covered covered = this.structures.covered(type);
        Double datasetClearance = polygon.clearance();
        int clearance = datasetClearance != null ? Math.max(1, (int) Math.round(datasetClearance)) : covered.clearance();
        return new StructureElement(type, floorY, clearance, covered.roofThickness(), 0,
                top, covered.roofBlock(), covered.fillBlock(), polygon.datasetPriority());
    }

    /**
     * Overlapping datasets (or the seam between two axes) can put the same structure into a column twice: of two
     * elements of the same type at about the same height, only the one from the higher-priority dataset is kept.
     */
    static StructureElement @NonNull [] deduplicate(@NonNull List<StructureElement> elements) {
        if (elements.size() == 1) return new StructureElement[]{elements.getFirst()};
        List<StructureElement> sorted = new ArrayList<>(elements);
        sorted.sort((a, b) -> Double.compare(b.priority(), a.priority())); // stable: paint order within a priority
        List<StructureElement> kept = new ArrayList<>(sorted.size());
        for (StructureElement element : sorted) {
            boolean duplicate = false;
            for (StructureElement other : kept) {
                if (other.type() != element.type()) continue;
                int distance = element.type().isCovered()
                        ? Math.max(element.clearance(), other.clearance())
                        : SAME_DECK_DISTANCE;
                if (Math.abs(other.floorY() - element.floorY()) < distance) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) kept.add(element);
        }
        return kept.toArray(new StructureElement[0]);
    }

    static @Nullable RoadPolygon @NonNull [] paintGrid(@NonNull List<RoadPolygon> polygons, int baseX, int baseZ) {
        RoadPolygon[] grid = new RoadPolygon[16 * 16];
        for (RoadPolygon polygon : polygons) {
            polygon.fill(grid, 16, baseX, baseZ);
        }
        fillGaps(grid, polygons, baseX, baseZ);
        return grid;
    }

    static void fillGaps(@Nullable RoadPolygon @NonNull [] grid, @NonNull List<RoadPolygon> polygons, int baseX, int baseZ) {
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
