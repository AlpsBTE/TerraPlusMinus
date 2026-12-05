package de.btegermany.terraplusminus.gen.structure;

import com.fasterxml.jackson.databind.JsonNode;
import net.buildtheearth.terraminusminus.substitutes.BlockState;
import net.buildtheearth.terraminusminus.substitutes.TerraBukkit;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.bukkit.block.data.BlockData;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * Parses the {@code "structures"} section of a feature config:
 * <pre>
 * "structures": {
 *     "bridge":  { "enabled": true, "deck_thickness": 1, "deck_block": "minecraft:smooth_stone", "min_air_gap": 2 },
 *     "tunnel":  { "enabled": true, "clearance": 5, "roof_thickness": 1, "roof_block": "minecraft:smooth_stone", "fill_block": "minecraft:stone" },
 *     "gallery": { "enabled": true, "clearance": 5, "roof_thickness": 1, "roof_block": "minecraft:smooth_stone", "fill_block": "minecraft:stone" }
 * }
 * </pre>
 * Everything is optional. A missing value takes its default; an invalid type section is replaced by the defaults
 * of that type, with a warning. Deck, roof and fill blocks must not fall under gravity (sand, gravel, concrete
 * powder, ...): they hang over air.
 */
public final class StructureSettingsParser {
    private StructureSettingsParser() {
    }

    public static @NonNull StructureSettings parse(@Nullable JsonNode node, @NonNull ComponentLogger logger, @NonNull String source) {
        if (node == null || node.isNull()) return StructureSettings.defaults();
        if (!node.isObject()) {
            logger.warn("'structures' in '{}' must be an object, using the defaults", source);
            return StructureSettings.defaults();
        }

        StructureSettings.Bridge bridge;
        try {
            bridge = parseBridge(node.get("bridge"));
        } catch (IllegalArgumentException e) {
            logger.warn("Invalid 'structures.bridge' in '{}', using the defaults: {}", source, e.getMessage());
            bridge = StructureSettings.defaultBridge();
        }
        StructureSettings.Covered tunnel = parseCoveredOrDefault(node, StructureType.TUNNEL, logger, source);
        StructureSettings.Covered gallery = parseCoveredOrDefault(node, StructureType.GALLERY, logger, source);
        return new StructureSettings(bridge, tunnel, gallery);
    }

    private static StructureSettings.Covered parseCoveredOrDefault(JsonNode node, StructureType type, ComponentLogger logger, String source) {
        try {
            return parseCovered(node.get(type.configName()));
        } catch (IllegalArgumentException e) {
            logger.warn("Invalid 'structures.{}' in '{}', using the defaults: {}", type.configName(), source, e.getMessage());
            return StructureSettings.defaultCovered();
        }
    }

    private static StructureSettings.Bridge parseBridge(@Nullable JsonNode node) {
        StructureSettings.Bridge defaults = StructureSettings.defaultBridge();
        if (node == null || node.isNull()) return defaults;
        requireObject(node);
        return new StructureSettings.Bridge(
                bool(node, "enabled", defaults.enabled()),
                positiveInt(node, "deck_thickness", defaults.deckThickness(), 1),
                block(node, "deck_block", defaults.deckBlock()),
                positiveInt(node, "min_air_gap", defaults.minAirGap(), 1)
        );
    }

    private static StructureSettings.Covered parseCovered(@Nullable JsonNode node) {
        StructureSettings.Covered defaults = StructureSettings.defaultCovered();
        if (node == null || node.isNull()) return defaults;
        requireObject(node);
        return new StructureSettings.Covered(
                bool(node, "enabled", defaults.enabled()),
                positiveInt(node, "clearance", defaults.clearance(), 1),
                positiveInt(node, "roof_thickness", defaults.roofThickness(), 1),
                block(node, "roof_block", defaults.roofBlock()),
                block(node, "fill_block", defaults.fillBlock())
        );
    }

    private static void requireObject(JsonNode node) {
        if (!node.isObject()) throw new IllegalArgumentException("must be an object");
    }

    private static boolean bool(JsonNode node, String field, boolean fallback) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) return fallback;
        if (!value.isBoolean()) throw new IllegalArgumentException("'" + field + "' must be true or false");
        return value.booleanValue();
    }

    private static int positiveInt(JsonNode node, String field, int fallback, int min) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) return fallback;
        if (!value.canConvertToInt() || !value.isIntegralNumber() || value.intValue() < min) {
            throw new IllegalArgumentException("'" + field + "' must be a whole number of at least " + min);
        }
        return value.intValue();
    }

    private static BlockState block(JsonNode node, String field, BlockState fallback) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) return fallback;
        if (!value.isTextual()) throw new IllegalArgumentException("'" + field + "' must be a block state string");
        BlockState state;
        BlockData data;
        try {
            state = BlockState.parse(value.asText());
            data = TerraBukkit.toBukkitBlockData(state);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("'" + field + "': invalid block state '" + value.asText() + "': " + e.getMessage());
        }
        // these blocks hang over air: one that falls under gravity would come down as soon as the chunk updates
        if (data.getMaterial().hasGravity()) {
            throw new IllegalArgumentException("'" + field + "': '" + value.asText() + "' falls under gravity");
        }
        return state;
    }
}
