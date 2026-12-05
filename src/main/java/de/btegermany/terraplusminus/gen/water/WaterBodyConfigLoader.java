package de.btegermany.terraplusminus.gen.water;

import com.fasterxml.jackson.databind.JsonNode;
import de.btegermany.terraplusminus.Terraplusminus;
import de.btegermany.terraplusminus.gen.building.config.DatasetExtent;
import net.buildtheearth.terraminusminus.TerraConstants;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.jspecify.annotations.NonNull;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class WaterBodyConfigLoader {
    public static final String CONFIG_FILE = "water_bodies.json5";

    private WaterBodyConfigLoader() {
    }

    public static @NonNull WaterBodyConfig load(@NonNull Terraplusminus plugin) {
        ComponentLogger logger = plugin.getComponentLogger();
        Path path = plugin.getDataPath().resolve(CONFIG_FILE);
        if (!Files.exists(path)) return WaterBodyConfig.disabled();

        try {
            JsonNode root = TerraConstants.JSON_MAPPER.readTree(path.toFile());
            if (root == null || !root.isObject()) {
                throw new IllegalArgumentException("the file must contain a top-level object");
            }

            boolean enabled = root.path("enabled").asBoolean(true);
            int osmRimRadius = root.path("osm_rim_radius").asInt(WaterBodyConfig.DEFAULT_OSM_RIM_RADIUS);
            if (osmRimRadius < 0 || osmRimRadius > 64) {
                throw new IllegalArgumentException("osm_rim_radius must be between 0 and 64");
            }

            List<WaterBodyConfig.DatasetConfig> datasets = new ArrayList<>();
            Set<String> datasetIds = new HashSet<>();
            JsonNode datasetsNode = root.get("datasets");
            if (datasetsNode != null && datasetsNode.isArray()) {
                for (JsonNode node : datasetsNode) {
                    try {
                        WaterBodyConfig.DatasetConfig dataset = parseDataset(node, plugin.getDataPath());
                        if (dataset == null) continue; // disabled
                        if (!datasetIds.add(dataset.id())) {
                            throw new IllegalArgumentException("duplicate dataset id '" + dataset.id() + "'");
                        }
                        if (!Files.isDirectory(dataset.path())) {
                            throw new IllegalArgumentException("dataset '" + dataset.id() + "' directory '" + dataset.path() + "' does not exist");
                        }
                        datasets.add(dataset);
                    } catch (RuntimeException e) {
                        logger.warn("Skipping invalid water body dataset entry in '{}': {}", path, e.getMessage());
                    }
                }
            }

            WaterBodyConfig config = new WaterBodyConfig(enabled, osmRimRadius, List.copyOf(datasets));
            logger.info("Loaded {} water body dataset(s) from '{}' (enabled: {})", datasets.size(), path, enabled);
            return config;
        } catch (Exception e) {
            logger.error("Failed to load {}: water bodies are disabled. Reason: {}", CONFIG_FILE, e.getMessage(), e);
            return WaterBodyConfig.disabled();
        }
    }

    private static WaterBodyConfig.DatasetConfig parseDataset(@NonNull JsonNode node, @NonNull Path dataPath) {
        String id = requiredText(node, "id");
        if (!node.path("enabled").asBoolean(true)) return null;

        JsonNode boundsNode = node.get("bounds");
        if (boundsNode == null || !boundsNode.isObject()) {
            throw new IllegalArgumentException("dataset '" + id + "' is missing its 'bounds' object");
        }

        double tileSizeDegrees = node.path("tile_size_degrees").asDouble(1.0d / 32.0d);
        if (!(tileSizeDegrees > 0.0d)) {
            throw new IllegalArgumentException("dataset '" + id + "': tile_size_degrees must be positive");
        }

        int fallbackMaxDepth = node.path("fallback_max_depth").asInt(WaterBodyConfig.DEFAULT_FALLBACK_MAX_DEPTH);
        if (fallbackMaxDepth < 1 || fallbackMaxDepth > 64) {
            throw new IllegalArgumentException("dataset '" + id + "': fallback_max_depth must be between 1 and 64");
        }

        return new WaterBodyConfig.DatasetConfig(
                id,
                node.path("priority").asDouble(0.0d),
                DatasetExtent.fromJson(boundsNode),
                dataPath.resolve(requiredText(node, "path")),
                tileSizeDegrees,
                fallbackMaxDepth,
                node.path("replace_osm_water").asBoolean(true)
        );
    }

    private static String requiredText(@NonNull JsonNode node, @NonNull String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("missing text field '" + field + "'");
        }
        return value.asText();
    }
}
