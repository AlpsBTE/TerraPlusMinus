package de.btegermany.terraplusminus.gen.structure;

import org.jspecify.annotations.NonNull;

import java.util.List;

/**
 * The 3D centreline of a structure, in projected block coordinates, with the real-world height of the
 * structure's surface (metres, in the datum of the generator's elevation data) at every vertex.
 * <p>
 * The height of any column is the height of the nearest point on the axis, interpolated along its segment.
 */
public final class StructureAxis {
    private final String id;
    private final StructureType type;
    private final int level;
    // one array per line part, each holding x, z, height triples
    private final double[][] parts;

    /**
     * @param parts the line parts, each a flat array of {@code x, z, height} triples with at least two vertices
     */
    public StructureAxis(@NonNull String id, @NonNull StructureType type, int level, @NonNull List<double[]> parts) {
        if (parts.isEmpty()) throw new IllegalArgumentException("axis '" + id + "' has no parts");
        for (double[] part : parts) {
            if (part.length < 6 || part.length % 3 != 0) {
                throw new IllegalArgumentException("axis '" + id + "' has a part with fewer than two vertices");
            }
        }
        this.id = id;
        this.type = type;
        this.level = level;
        this.parts = parts.toArray(new double[0][]);
    }

    public @NonNull String id() {
        return this.id;
    }

    public @NonNull StructureType type() {
        return this.type;
    }

    public int level() {
        return this.level;
    }

    /**
     * The height (real-world metres) of the nearest point on the axis to the given projected position.
     */
    public double heightAt(double x, double z) {
        double bestDistance = Double.POSITIVE_INFINITY;
        double bestHeight = Double.NaN;
        for (double[] part : this.parts) {
            for (int i = 0; i + 5 < part.length; i += 3) {
                double x0 = part[i];
                double z0 = part[i + 1];
                double h0 = part[i + 2];
                double dx = part[i + 3] - x0;
                double dz = part[i + 4] - z0;
                double lengthSq = dx * dx + dz * dz;
                double t = lengthSq > 0.0d ? ((x - x0) * dx + (z - z0) * dz) / lengthSq : 0.0d;
                t = Math.max(0.0d, Math.min(1.0d, t));
                double px = x0 + t * dx - x;
                double pz = z0 + t * dz - z;
                double distance = px * px + pz * pz;
                if (distance < bestDistance) {
                    bestDistance = distance;
                    bestHeight = h0 + t * (part[i + 5] - h0);
                }
            }
        }
        return bestHeight;
    }

    @Override
    public String toString() {
        return "StructureAxis{id='" + this.id + "', type=" + this.type + ", level=" + this.level + ", parts=" + this.parts.length + "}";
    }
}
