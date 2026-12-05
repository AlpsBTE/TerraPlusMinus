package de.btegermany.terraplusminus.gen.structure;

import com.fasterxml.jackson.databind.JsonNode;
import net.buildtheearth.terraminusminus.TerraConstants;
import net.buildtheearth.terraminusminus.projection.GeographicProjection;
import net.buildtheearth.terraminusminus.projection.OutOfProjectionBoundsException;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads one axis tile ({@code <dataset>/structure/<x>/<z>.json}, see {@code tools/STRUCTURES.md}).
 * <p>
 * Terra--'s GeoJSON parser drops the third coordinate, so the axis tiles are read with Jackson instead. Lines that
 * are not a valid axis (no id, unknown structure, a vertex without height, out of projection bounds) are skipped.
 */
public final class StructureAxisReader {
    /** Directory of the axis tiles inside a dataset directory. */
    public static final String DIRECTORY = "structure";

    private StructureAxisReader() {
    }

    public static @NonNull Path tileFile(@NonNull Path datasetPath, int tileX, int tileZ) {
        return datasetPath.resolve(DIRECTORY).resolve(tileX + "/" + tileZ + ".json");
    }

    /**
     * Reads the axes of a tile, keyed by id. A missing file means the tile has no axes.
     *
     * @throws IOException if the file exists but cannot be read
     */
    public static @NonNull Map<String, StructureAxis> read(@NonNull Path file, @NonNull GeographicProjection projection) throws IOException {
        if (!Files.exists(file)) return Map.of();
        Map<String, StructureAxis> axes = new HashMap<>();
        try (BufferedReader reader = Files.newBufferedReader(file)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                StructureAxis axis = parse(line, projection);
                if (axis != null) axes.putIfAbsent(axis.id(), axis);
            }
        }
        return axes;
    }

    static @Nullable StructureAxis parse(@NonNull String line, @NonNull GeographicProjection projection) {
        JsonNode feature;
        try {
            feature = TerraConstants.JSON_MAPPER.readTree(line);
        } catch (IOException e) {
            return null;
        }
        if (feature == null || !"Feature".equals(feature.path("type").asText())) return null;

        JsonNode idNode = feature.get("id");
        if (idNode == null || !idNode.isValueNode() || idNode.asText().isBlank()) return null;
        JsonNode properties = feature.path("properties");
        StructureType type = StructureType.fromName(properties.path("structure").asText(null));
        if (type == null) return null;
        int level = properties.path("level").asInt(0);

        JsonNode geometry = feature.path("geometry");
        JsonNode coordinates = geometry.path("coordinates");
        List<JsonNode> lines = new ArrayList<>();
        switch (geometry.path("type").asText()) {
            case "LineString" -> lines.add(coordinates);
            case "MultiLineString" -> coordinates.forEach(lines::add);
            default -> {
                return null;
            }
        }

        List<double[]> parts = new ArrayList<>(lines.size());
        try {
            for (JsonNode lineNode : lines) {
                if (!lineNode.isArray() || lineNode.size() < 2) continue;
                double[] part = new double[lineNode.size() * 3];
                int i = 0;
                for (JsonNode point : lineNode) {
                    if (!point.isArray() || point.size() < 3 || !point.get(2).isNumber()) return null; // no height
                    double[] projected = projection.fromGeo(point.get(0).asDouble(), point.get(1).asDouble());
                    part[i++] = projected[0];
                    part[i++] = projected[1];
                    part[i++] = point.get(2).asDouble();
                }
                parts.add(part);
            }
        } catch (OutOfProjectionBoundsException e) {
            return null;
        }
        if (parts.isEmpty()) return null;
        return new StructureAxis(idNode.asText(), type, level, parts);
    }
}
