package de.btegermany.terraplusminus.gen.structure;

import net.buildtheearth.terraminusminus.substitutes.BlockState;
import org.jspecify.annotations.NonNull;

/**
 * How structures are built, per structure type. Every feature that carries structures (roads, later rail)
 * reads these from a {@code "structures"} section of its own config, see {@link StructureSettingsParser}.
 */
public record StructureSettings(@NonNull Bridge bridge, @NonNull Covered tunnel, @NonNull Covered gallery) {

    /**
     * @param deckThickness blocks of deck, the surface block included
     * @param deckBlock     the block below the surface block
     * @param minAirGap     a deck needs at least this many blocks between it and the terrain, otherwise the surface
     *                      is painted on the terrain instead (bridge ends, where the deck meets the ground)
     */
    public record Bridge(boolean enabled, int deckThickness, @NonNull BlockState deckBlock, int minAirGap) {
    }

    /**
     * @param clearance     blocks of free space above the surface block, unless the dataset gives one
     * @param roofThickness blocks of roof, placed where the terrain does not close the space
     * @param roofBlock     the roof block
     * @param fillBlock     the block that fills the gap between the terrain and a surface lying above it
     */
    public record Covered(boolean enabled, int clearance, int roofThickness, @NonNull BlockState roofBlock,
                          @NonNull BlockState fillBlock) {
    }

    // Built on demand: block states need Terra--'s block state builder, which the platform registers at startup
    public static @NonNull Bridge defaultBridge() {
        return new Bridge(true, 1, BlockState.parse("minecraft:smooth_stone"), 2);
    }

    public static @NonNull Covered defaultCovered() {
        return new Covered(true, 5, 1, BlockState.parse("minecraft:smooth_stone"), BlockState.parse("minecraft:stone"));
    }

    public static @NonNull StructureSettings defaults() {
        return new StructureSettings(defaultBridge(), defaultCovered(), defaultCovered());
    }

    public boolean enabled(@NonNull StructureType type) {
        return switch (type) {
            case BRIDGE -> this.bridge.enabled();
            case TUNNEL -> this.tunnel.enabled();
            case GALLERY -> this.gallery.enabled();
        };
    }

    /** The settings of a covered type (tunnel or gallery). */
    public @NonNull Covered covered(@NonNull StructureType type) {
        return switch (type) {
            case TUNNEL -> this.tunnel;
            case GALLERY -> this.gallery;
            case BRIDGE -> throw new IllegalArgumentException("bridges are not covered");
        };
    }
}
