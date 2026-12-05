package de.btegermany.terraplusminus.gen.surface;

import de.btegermany.terraplusminus.gen.water.WaterKind;
import lombok.NonNull;

public record WaterContext(@NonNull WaterKind kind, int depth) {
    public static final WaterContext DRY = new WaterContext(WaterKind.NONE, 0);

    // breaking news: water is wet!
    public boolean isWet() {
        return this.kind != WaterKind.NONE && this.depth > 0;
    }
}
