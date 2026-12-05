package de.btegermany.terraplusminus.gen.water;

import lombok.NonNull;
import net.buildtheearth.terraminusminus.dataset.TiledDataset;
import net.buildtheearth.terraminusminus.dataset.geojson.GeoJson;
import net.buildtheearth.terraminusminus.dataset.geojson.GeoJsonObject;
import net.buildtheearth.terraminusminus.dataset.geojson.Geometry;
import net.buildtheearth.terraminusminus.dataset.geojson.geometry.MultiPolygon;
import net.buildtheearth.terraminusminus.dataset.geojson.geometry.Polygon;
import net.buildtheearth.terraminusminus.dataset.geojson.object.Feature;
import net.buildtheearth.terraminusminus.projection.EquirectangularProjection;
import net.buildtheearth.terraminusminus.projection.GeographicProjection;
import net.buildtheearth.terraminusminus.projection.OutOfProjectionBoundsException;
import net.buildtheearth.terraminusminus.substitutes.ChunkPos;
import net.buildtheearth.terraminusminus.util.CornerBoundingBox2d;
import net.buildtheearth.terraminusminus.util.bvh.BVH;
import net.buildtheearth.terraminusminus.util.bvh.Bounds2d;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static net.daporkchop.lib.common.util.PorkUtil.uncheckedCast;

public final class WaterBodyDataset extends TiledDataset<BVH<WaterPolygon>> {
    private static final WaterPolygon[] EMPTY = new WaterPolygon[0];

    private final WaterBodyConfig.DatasetConfig config;
    private final GeographicProjection geometryProjection;

    public WaterBodyDataset(@NonNull WaterBodyConfig.DatasetConfig config, @NonNull GeographicProjection geometryProjection) {
        super(new EquirectangularProjection(), config.tileSizeDegrees());
        this.config = config;
        this.geometryProjection = geometryProjection;
    }

    @Override
    public @NonNull CompletableFuture<BVH<WaterPolygon>> load(@NonNull ChunkPos key) {
        Path tileFile = this.tileFile(key);
        if (!Files.exists(tileFile)) return CompletableFuture.completedFuture(BVH.of(EMPTY));

        List<WaterPolygon> polygons = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(tileFile)) {
            String line;
            int lineNumber = 0;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.isBlank()) continue;
                WaterPolygon polygon = this.parseFeature(line, key, lineNumber);
                if (polygon != null) polygons.add(polygon);
            }
        } catch (IOException | RuntimeException e) {
            return CompletableFuture.completedFuture(BVH.of(EMPTY));
        }
        return CompletableFuture.completedFuture(BVH.of(polygons.toArray(EMPTY)));
    }

    private WaterPolygon parseFeature(String line, ChunkPos tile, int lineNumber) {
        GeoJsonObject obj = GeoJson.parse(line);
        if (!(obj instanceof Feature feature)) return null;

        Map<String, String> properties = feature.properties();
        if (properties == null) return null;

        WaterKind kind = WaterKind.fromName(properties.get("kind"));
        if (kind != WaterKind.LAKE && kind != WaterKind.RIVER) return null;

        double surfaceElevation = kind.hasLevel() ? parseDouble(properties.get("surface_elevation")) : Double.NaN;
        if (kind.hasLevel() && !Double.isFinite(surfaceElevation)) return null;

        int fallbackMaxDepth = this.config.fallbackMaxDepth();
        double featureMaxDepth = parseDouble(properties.get("fallback_max_depth"));
        if (Double.isFinite(featureMaxDepth) && featureMaxDepth >= 1.0d) {
            fallbackMaxDepth = (int) Math.min(featureMaxDepth, 64.0d);
        }

        Geometry geometry = feature.geometry();
        if (geometry instanceof Polygon polygon) {
            geometry = new MultiPolygon(new Polygon[]{polygon});
        }
        if (!(geometry instanceof MultiPolygon multiPolygon)) return null;

        MultiPolygon projected;
        try {
            projected = multiPolygon.project(this.geometryProjection::fromGeo);
        } catch (OutOfProjectionBoundsException e) {
            return null;
        }
        String featureId = properties.get("id");
        if (featureId == null) featureId = feature.id();
        if (featureId == null) featureId = tile.x() + "_" + tile.z() + "_" + lineNumber;
        return new WaterPolygon(this.config.id() + ":" + featureId, this.config.priority(), kind, surfaceElevation, fallbackMaxDepth, projected);
    }

    private static double parseDouble(String value) {
        if (value == null || value.isBlank()) return Double.NaN;
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    public CompletableFuture<BVH<WaterPolygon> @NonNull []> getAsync(@NonNull CornerBoundingBox2d bounds) throws OutOfProjectionBoundsException {
        Bounds2d localBounds = bounds.fromGeo(this.projection).axisAlign();
        ChunkPos[] tiles = localBounds.toTiles(this.tileSize);

        boolean anyTileExists = false;
        for (ChunkPos tile : tiles) {
            if (Files.exists(this.tileFile(tile))) {
                anyTileExists = true;
                break;
            }
        }
        if (!anyTileExists) return CompletableFuture.completedFuture(null);

        CompletableFuture<BVH<WaterPolygon>>[] futures = uncheckedCast(
                Arrays.stream(tiles).map(this::getAsync).toArray(CompletableFuture[]::new)
        );
        return CompletableFuture.allOf(futures).thenApply(unused ->
                uncheckedCast(Arrays.stream(futures).map(CompletableFuture::join).toArray(BVH[]::new))
        );
    }

    public @NonNull WaterBodyConfig.DatasetConfig config() {
        return this.config;
    }

    public void invalidateCache() {
        this.cache.invalidateAll();
    }

    private Path tileFile(ChunkPos tile) {
        return this.config.path().resolve("tile").resolve(tile.x() + "/" + tile.z() + ".json");
    }
}
