package de.btegermany.terraplusminus.gen.util;

import lombok.NonNull;
import net.buildtheearth.terraminusminus.TerraConstants;
import net.buildtheearth.terraminusminus.dataset.geojson.geometry.LineString;
import net.buildtheearth.terraminusminus.dataset.geojson.geometry.MultiPolygon;
import net.buildtheearth.terraminusminus.dataset.geojson.geometry.Point;
import net.buildtheearth.terraminusminus.dataset.geojson.geometry.Polygon;
import net.buildtheearth.terraminusminus.dataset.vector.geometry.Segment;
import net.buildtheearth.terraminusminus.util.bvh.Bounds2d;
import net.buildtheearth.terraminusminus.util.interval.IntervalTree;
import net.daporkchop.lib.common.math.PMath;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static net.daporkchop.lib.common.math.PMath.clamp;
import static net.daporkchop.lib.common.math.PMath.floorI;

public final class PolygonRasterizer implements Bounds2d {
    private final IntervalTree<Segment> segments;
    private final double minX;
    private final double maxX;
    private final double minZ;
    private final double maxZ;

    public PolygonRasterizer(@NonNull MultiPolygon polygons) {
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;
        List<Segment> segmentList = new ArrayList<>();

        for (Polygon polygon : polygons.polygons()) {
            for (Point point : polygon.outerRing().points()) {
                minX = Math.min(minX, point.lon());
                maxX = Math.max(maxX, point.lon());
                minZ = Math.min(minZ, point.lat());
                maxZ = Math.max(maxZ, point.lat());
            }
            convertToSegments(polygon.outerRing(), segmentList);
            for (LineString innerRing : polygon.innerRings()) {
                convertToSegments(innerRing, segmentList);
            }
        }

        this.minX = minX;
        this.maxX = maxX;
        this.minZ = minZ;
        this.maxZ = maxZ;
        this.segments = new IntervalTree<>(segmentList);
    }

    public boolean @NonNull [] @NonNull [] insideMask(int gridSize, int gridBaseX, int gridBaseZ) {
        boolean[][] insideMask = new boolean[gridSize + 2][gridSize + 2];
        for (int ex = 0; ex < gridSize + 2; ex++) {
            double[] points = this.getIntersectionPoints(gridBaseX + ex - 1);
            for (int i = 0; i + 1 < points.length; ) {
                int min = clamp(floorI(points[i++]) - gridBaseZ, -1, gridSize + 1);
                int max = clamp(floorI(points[i++]) - gridBaseZ, -1, gridSize + 1);
                for (int z = min; z < max; z++) {
                    insideMask[ex][z + 1] = true;
                }
            }
        }
        return insideMask;
    }

    public double @NonNull [] crossings(double x) {
        if (x < this.minX || x > this.maxX) return TerraConstants.EMPTY_DOUBLE_ARRAY;
        List<Segment> segs = this.segments.getAllIntersecting(x);
        double[] arr = new double[segs.size()];
        int count = 0;
        for (Segment s : segs) {
            double x0 = s.x0();
            double x1 = s.x1();
            if ((x0 <= x) == (x1 <= x)) continue;

            arr[count++] = s.z0() + (s.z1() - s.z0()) * ((x - x0) / (x1 - x0));
        }
        Arrays.sort(arr, 0, count);
        return count == arr.length ? arr : Arrays.copyOf(arr, count);
    }

    public static double @NonNull [] unionSpans(@NonNull List<double[]> crossings) {
        int total = 0;
        for (double[] c : crossings) total += c.length;
        if (total == 0) return TerraConstants.EMPTY_DOUBLE_ARRAY;

        double[][] spans = new double[total / 2][];
        int count = 0;
        for (double[] c : crossings) {
            for (int i = 0; i + 1 < c.length; i += 2) {
                spans[count++] = new double[]{c[i], c[i + 1]};
            }
        }
        Arrays.sort(spans, 0, count, Comparator.comparingDouble(a -> a[0]));

        double[] merged = new double[count * 2];
        int size = 0;
        for (int i = 0; i < count; i++) {
            double start = spans[i][0];
            double end = spans[i][1];

            if (size > 0 && start <= merged[size - 1]) {
                merged[size - 1] = Math.max(merged[size - 1], end);
            } else {
                merged[size++] = start;
                merged[size++] = end;
            }
        }
        return Arrays.copyOf(merged, size);
    }

    public static void addSpanCoverage(float @NonNull [] coverage, double @NonNull [] spans, double windowStart, float weight) {
        int cells = coverage.length;
        for (int i = 0; i + 1 < spans.length; i += 2) {
            double start = spans[i];
            double end = spans[i + 1];
            int from = Math.max(0, floorI(start - windowStart));
            int to = Math.min(cells - 1, floorI(end - windowStart));

            for (int z = from; z <= to; z++) {
                double cellStart = windowStart + z;
                double overlap = Math.min(end, cellStart + 1.0d) - Math.max(start, cellStart);
                if (overlap > 0.0d) coverage[z] += (float) (overlap * weight);
            }
        }
    }

    /**
     * uses even-odd rule to check whether the given point is inside the polygon
     */
    public boolean contains(double x, double z) {
        if (x < this.minX || x > this.maxX || z < this.minZ || z > this.maxZ) return false;
        List<Segment> segs = this.segments.getAllIntersecting(x);
        boolean inside = false;
        for (Segment s : segs) {
            if (s.x0() == s.x1()) continue;
            double t = (s.x0() - x) / (s.x0() - s.x1());
            if (t < 0.0d || t >= 1.0d) continue; // half-open, so shared vertices are counted once
            if (PMath.lerp(s.z0(), s.z1(), t) > z) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static void convertToSegments(@NonNull LineString line, @NonNull List<Segment> segments) {
        Point[] points = line.points();
        Point prev = points[0];
        for (int i = 1; i < points.length; i++) {
            Point next = points[i];
            segments.add(new Segment(prev.lon(), prev.lat(), next.lon(), next.lat()));
            prev = next;
        }
    }

    private double[] getIntersectionPoints(int pos) {
        int retries = 0;
        double offset = 0.5d;
        do {
            double center = pos + offset;
            List<Segment> segs = this.segments.getAllIntersecting(center);
            if ((segs.size() & 1) != 0) {
                offset = 0.45d + ThreadLocalRandom.current().nextDouble() * 0.1d;
                continue;
            }

            int size = segs.size();
            if (size == 0) return TerraConstants.EMPTY_DOUBLE_ARRAY;
            double[] arr = new double[size];
            int i = 0;
            for (Segment s : segs) {
                arr[i++] = PMath.lerp(s.z0(), s.z1(), (s.x0() - center) / (s.x0() - s.x1()));
            }
            Arrays.sort(arr);
            return arr;
        } while (retries++ < 3);
        return TerraConstants.EMPTY_DOUBLE_ARRAY;
    }

    @Override
    public double minX() {
        return this.minX;
    }

    @Override
    public double maxX() {
        return this.maxX;
    }

    @Override
    public double minZ() {
        return this.minZ;
    }

    @Override
    public double maxZ() {
        return this.maxZ;
    }
}
