package de.btegermany.terraplusminus.gen.structure;

import net.buildtheearth.terraminusminus.substitutes.BlockState;
import org.jspecify.annotations.NonNull;

/**
 * One structure in one column, fully resolved, so placing it needs nothing else.
 *
 * @param type          the structure type
 * @param floorY        real-world height (metres, generator datum) of the surface block
 * @param clearance     blocks of free space above the surface block (covered types)
 * @param thickness     deck thickness (bridges) or roof thickness (covered types), in blocks
 * @param minAirGap     bridges: blocks needed between deck and terrain to float, closer decks rest on the terrain
 * @param top           the surface block
 * @param body          the block below the surface block (bridges) or of the roof (covered types)
 * @param fill          the block between the terrain and a surface lying above it (covered types and resting bridges)
 * @param priority      the priority of the dataset the element comes from (resolves overlapping datasets)
 */
public record StructureElement(
        @NonNull StructureType type,
        int floorY,
        int clearance,
        int thickness,
        int minAirGap,
        @NonNull BlockState top,
        @NonNull BlockState body,
        @NonNull BlockState fill,
        double priority
) {
}
