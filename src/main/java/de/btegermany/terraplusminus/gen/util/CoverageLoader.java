package de.btegermany.terraplusminus.gen.util;

import de.btegermany.terraplusminus.gen.building.config.DatasetExtent;
import net.buildtheearth.terraminusminus.dataset.geojson.GeoJson;
import net.buildtheearth.terraminusminus.dataset.geojson.GeoJsonObject;
import net.buildtheearth.terraminusminus.dataset.geojson.Geometry;
import net.buildtheearth.terraminusminus.dataset.geojson.geometry.GeometryCollection;
import net.buildtheearth.terraminusminus.dataset.geojson.geometry.LineString;
import net.buildtheearth.terraminusminus.dataset.geojson.geometry.MultiPolygon;
import net.buildtheearth.terraminusminus.dataset.geojson.geometry.Point;
import net.buildtheearth.terraminusminus.dataset.geojson.geometry.Polygon;
import net.buildtheearth.terraminusminus.dataset.geojson.object.Feature;
import net.buildtheearth.terraminusminus.dataset.geojson.object.FeatureCollection;
import net.buildtheearth.terraminusminus.projection.GeographicProjection;
import net.buildtheearth.terraminusminus.projection.OutOfProjectionBoundsException;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class CoverageLoader {
    public static final String COVERAGE_FILE = "coverage.geojson";

    // number of points per edge used to approximate a bounds rectangle in projected space
    private static final int BOUNDS_EDGE_POINTS = 32;

    private CoverageLoader() {
    }

    public record Coverage(@NonNull PolygonRasterizer shape, @NonNull String source) {
    }

    public static @Nullable Coverage load(
            @NonNull Path coverageFile,
            @NonNull DatasetExtent bounds,
            @NonNull GeographicProjection projection
    ) throws IOException {
        boolean fromFile = Files.exists(coverageFile);
        String source = fromFile ? coverageFile.toString() : "configured bounds";
        MultiPolygon geo = fromFile ? readPolygons(coverageFile) : boundsPolygon(bounds);
        if (geo.polygons().length == 0) {
            throw new IllegalArgumentException("coverage '" + source + "' contains no polygons");
        }
        MultiPolygon projected = projectLenient(geo, projection);
        return projected.polygons().length == 0 ? null : new Coverage(new PolygonRasterizer(projected), source);
    }

    private static MultiPolygon readPolygons(Path file) throws IOException {
        GeoJsonObject root;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            root = GeoJson.parse(reader);
        }
        List<Polygon> polygons = new ArrayList<>();
        collectPolygons(root, polygons);
        return new MultiPolygon(polygons.toArray(new Polygon[0]));
    }

    private static void collectPolygons(GeoJsonObject object, List<Polygon> out) {
        if (object instanceof FeatureCollection collection) {
            for (Feature feature : collection) collectPolygons(feature, out);
        } else if (object instanceof Feature feature) {
            collectPolygons(feature.geometry(), out);
        } else if (object instanceof Polygon polygon) {
            out.add(polygon);
        } else if (object instanceof MultiPolygon multiPolygon) {
            out.addAll(List.of(multiPolygon.polygons()));
        } else if (object instanceof GeometryCollection collection) {
            for (Geometry geometry : collection) collectPolygons(geometry, out);
        }
    }

    private static MultiPolygon boundsPolygon(DatasetExtent bounds) {
        Point[] ring = new Point[BOUNDS_EDGE_POINTS * 4 + 1];
        int i = 0;
        for (int k = 0; k < BOUNDS_EDGE_POINTS; k++) {
            double t = (double) k / BOUNDS_EDGE_POINTS;
            ring[i++] = new Point(lerp(bounds.minLon(), bounds.maxLon(), t), bounds.minLat());
        }
        for (int k = 0; k < BOUNDS_EDGE_POINTS; k++) {
            double t = (double) k / BOUNDS_EDGE_POINTS;
            ring[i++] = new Point(bounds.maxLon(), lerp(bounds.minLat(), bounds.maxLat(), t));
        }
        for (int k = 0; k < BOUNDS_EDGE_POINTS; k++) {
            double t = (double) k / BOUNDS_EDGE_POINTS;
            ring[i++] = new Point(lerp(bounds.maxLon(), bounds.minLon(), t), bounds.maxLat());
        }
        for (int k = 0; k < BOUNDS_EDGE_POINTS; k++) {
            double t = (double) k / BOUNDS_EDGE_POINTS;
            ring[i++] = new Point(bounds.minLon(), lerp(bounds.maxLat(), bounds.minLat(), t));
        }
        ring[i] = ring[0];
        return new MultiPolygon(new Polygon[]{new Polygon(new LineString(ring), new LineString[0])});
    }

    private static MultiPolygon projectLenient(MultiPolygon geo, GeographicProjection projection) {
        List<Polygon> projected = new ArrayList<>();
        for (Polygon polygon : geo.polygons()) {
            try {
                projected.add(polygon.project(projection::fromGeo));
            } catch (OutOfProjectionBoundsException ignored) {
                // out of bounds
            }
        }
        return new MultiPolygon(projected.toArray(new Polygon[0]));
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }
}
