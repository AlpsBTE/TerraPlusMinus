package de.btegermany.terraplusminus.gen.structure;

import de.btegermany.terraplusminus.gen.BlockMapper;
import de.btegermany.terraplusminus.gen.surface.ChunkNeighborhood;
import de.btegermany.terraplusminus.gen.water.ChunkTerrain;
import net.buildtheearth.terraminusminus.substitutes.BlockState;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.generator.ChunkGenerator;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Builds the baked structures of a chunk into the generated blocks. It runs after the terrain surface is
 * painted, so a structure always wins over the terrain. Heights are real-world metres until they are placed at
 * {@code height + yOffset}; everything outside the world's vertical bounds is skipped, so linked worlds work.
 * <ul>
 *     <li><b>Bridges</b> get a deck at their height; the terrain below is left untouched. Over water the deck stays
 *     above the water surface. Where the deck would lie closer to dry terrain than its minimum air gap (where a
 *     bridge meets the ground), it rests on the terrain and is filled down to it; where it is not above the
 *     terrain, the surface is painted on the terrain.</li>
 *     <li><b>Tunnels and galleries</b> get their surface block, free space above it (carved out of the terrain where
 *     needed) and a roof wherever the terrain does not close that space. A surface above the terrain is filled
 *     down to it. Below water, the space is kept below the bed, so it never opens into a river or lake.</li>
 * </ul>
 * Everything built must stay as generated once the chunk is updated: a surface block that falls under gravity
 * (sand, gravel, concrete powder, ...) gets a deck block below it, a falling terrain block above a carved space
 * is replaced by the roof block, and carved space next to water in a neighbouring column is filled instead.
 */
public final class StructurePlacer {
    /** Returned by {@link #deckHeight} when the bridge surface is painted on the terrain. */
    static final int ON_TERRAIN = Integer.MIN_VALUE;

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final Comparator<StructureElement> PLACE_ORDER = Comparator
            .comparing((StructureElement e) -> !e.type().isCovered()) // covered first, so decks win
            .thenComparingInt(StructureElement::floorY);

    private final BlockMapper blockMapper;
    private final Map<BlockState, BlockData> blockCache = new ConcurrentHashMap<>();
    private final BlockData air = Material.AIR.createBlockData();

    public StructurePlacer(@NonNull BlockMapper blockMapper) {
        this.blockMapper = blockMapper;
    }

    /**
     * @param neighborhood the chunk's terrain and that of its neighbours (for water next to carved space)
     * @param baseBlockX   the chunk's minimum block x
     * @param baseBlockZ   the chunk's minimum block z
     */
    public void apply(
            ChunkGenerator.@NonNull ChunkData chunkData,
            @NonNull ChunkTerrain terrain,
            @NonNull ChunkNeighborhood neighborhood,
            @NonNull BakedStructures structures,
            int baseBlockX,
            int baseBlockZ,
            int yOffset,
            int minWorldY,
            int maxWorldY
    ) {
        List<StructureElement> ordered = new ArrayList<>();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                StructureElement[] elements = structures.at(x, z);
                if (elements == null || elements.length == 0) continue;
                ordered.clear();
                for (StructureElement element : elements) ordered.add(element);
                ordered.sort(PLACE_ORDER);

                int ground = terrain.groundHeight(x, z);
                int waterSurface = ground + terrain.waterDepth(x, z);
                Column column = new Column(chunkData, x, z, baseBlockX + x, baseBlockZ + z, yOffset, minWorldY, maxWorldY);
                for (StructureElement element : ordered) {
                    if (element.type().isCovered()) {
                        this.placeCovered(column, element, ground, waterSurface, neighborhood);
                    } else {
                        this.placeBridge(column, element, ground, waterSurface);
                    }
                }
            }
        }
    }

    private void placeBridge(Column column, StructureElement element, int ground, int waterSurface) {
        int deck = deckHeight(element, ground, waterSurface);
        BlockData top = this.block(element.top());
        if (deck == ON_TERRAIN) {
            column.set(ground, top);
            return;
        }
        column.set(deck, top);
        // a deck closer to the terrain than its air gap rests on it: the space between is filled
        if (deck - ground < element.minAirGap()) {
            BlockData fill = this.block(element.fill());
            for (int y = ground + 1; y < deck; y++) column.set(y, fill);
        }
        BlockData body = this.block(element.body());
        // a surface block that falls under gravity needs a deck block below it
        int thickness = top.getMaterial().hasGravity() ? Math.max(2, element.thickness()) : element.thickness();
        for (int i = 1; i < thickness; i++) {
            column.set(deck - i, body);
        }
    }

    private void placeCovered(Column column, StructureElement element, int ground, int waterSurface,
                              ChunkNeighborhood neighborhood) {
        int floor = element.floorY();
        BlockData top = this.block(element.top());
        BlockData roof = this.block(element.body());
        BlockData fill = this.block(element.fill());

        if (waterSurface > ground) {
            // under water: the space must stay below the bed, which keeps sealing it
            if (floor >= ground) return;
            column.set(floor, top);
            int spaceTop = Math.min(floor + element.clearance(), ground - 1);
            this.carve(column, floor + 1, spaceTop, fill, neighborhood);
            this.holdCeiling(column, spaceTop + 1, roof);
            return;
        }

        if (floor > ground) {
            for (int y = ground + 1; y < floor; y++) column.set(y, fill);
        }
        column.set(floor, top);
        int roofBase = floor + element.clearance() + 1;
        this.carve(column, floor + 1, roofBase - 1, fill, neighborhood);
        if (ground < roofBase) {
            for (int i = 0; i < element.thickness(); i++) column.set(roofBase + i, roof);
        } else {
            this.holdCeiling(column, roofBase, roof);
        }
    }

    /**
     * Clears {@code from..to} (real-world heights), except where water in a neighbouring column reaches that
     * height: there the block is filled, so the water cannot flow into the space.
     */
    private void carve(Column column, int from, int to, BlockData fill, ChunkNeighborhood neighborhood) {
        if (to < from) return;
        // the heights at which a neighbouring column holds water: above its bed, up to its water surface
        int[] waterFrom = new int[SIDES.length];
        int[] waterTo = new int[SIDES.length];
        for (int i = 0; i < SIDES.length; i++) {
            int bx = column.blockX() + SIDES[i][0];
            int bz = column.blockZ() + SIDES[i][1];
            int surface = neighborhood.waterSurface(bx, bz);
            waterFrom[i] = surface == Integer.MIN_VALUE ? Integer.MAX_VALUE : neighborhood.height(bx, bz) + 1;
            waterTo[i] = surface;
        }
        for (int y = from; y <= to; y++) {
            boolean wet = false;
            for (int i = 0; i < SIDES.length && !wet; i++) wet = y >= waterFrom[i] && y <= waterTo[i];
            column.set(y, wet ? fill : this.air);
        }
    }

    /** A terrain block above carved space that falls under gravity is replaced by the roof block. */
    private void holdCeiling(Column column, int height, BlockData roof) {
        BlockData above = column.get(height);
        if (above != null && above.getMaterial().hasGravity()) column.set(height, roof);
    }

    /**
     * The real-world height of a bridge's surface block, or {@link #ON_TERRAIN} if it is not above the terrain
     * (the surface is then painted on the terrain).
     */
    static int deckHeight(@NonNull StructureElement bridge, int ground, int waterSurface) {
        if (waterSurface > ground) return Math.max(bridge.floorY(), waterSurface + 1);
        if (bridge.floorY() <= ground) return ON_TERRAIN;
        return bridge.floorY();
    }

    /**
     * The real-world height of the highest block an element puts above the terrain that one can stand on, or
     * {@link Integer#MIN_VALUE} if there is none.
     */
    static int walkableTop(@NonNull StructureElement element, int ground, int waterSurface) {
        if (!element.type().isCovered()) {
            int deck = deckHeight(element, ground, waterSurface);
            return deck == ON_TERRAIN ? Integer.MIN_VALUE : deck;
        }
        if (waterSurface > ground) return Integer.MIN_VALUE;
        int roofBase = element.floorY() + element.clearance() + 1;
        return ground < roofBase ? roofBase + element.thickness() - 1 : Integer.MIN_VALUE;
    }

    private BlockData block(BlockState state) {
        return this.blockCache.computeIfAbsent(state, this.blockMapper::map);
    }

    /** One column of the chunk, addressed in real-world heights. */
    private record Column(ChunkGenerator.ChunkData chunkData, int x, int z, int blockX, int blockZ,
                          int yOffset, int minWorldY, int maxWorldY) {
        void set(int height, BlockData block) {
            int y = height + this.yOffset;
            if (y < this.minWorldY || y >= this.maxWorldY) return;
            this.chunkData.setBlock(this.x, y, this.z, block);
        }

        BlockData get(int height) {
            int y = height + this.yOffset;
            if (y < this.minWorldY || y >= this.maxWorldY) return null;
            return this.chunkData.getBlockData(this.x, y, this.z);
        }
    }
}
