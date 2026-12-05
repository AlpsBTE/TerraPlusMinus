package de.btegermany.terraplusminus.gen.tree;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import de.btegermany.terraplusminus.Terraplusminus;
import de.btegermany.terraplusminus.gen.CustomBiomeProvider;
import de.btegermany.terraplusminus.gen.landcover.LandCoverBaker;
import de.btegermany.terraplusminus.gen.landcover.LandCoverType;
import de.btegermany.terraplusminus.gen.structure.BakedStructures;
import de.btegermany.terraplusminus.gen.water.ChunkTerrain;
import de.btegermany.terraplusminus.utils.Properties;
import net.buildtheearth.terraminusminus.generator.CachedChunkData;
import net.buildtheearth.terraminusminus.generator.EarthGeneratorPipelines;
import net.buildtheearth.terraminusminus.generator.data.TreeCoverBaker;
import net.buildtheearth.terraminusminus.substitutes.BlockState;
import net.daporkchop.lib.common.reference.ReferenceStrength;
import net.daporkchop.lib.common.reference.cache.Cached;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.jspecify.annotations.NonNull;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.BiFunction;


public class TreePopulator extends BlockPopulator {

    public static final Cached<byte[]> RNG_CACHE = Cached.threadLocal(() -> new byte[16 * 16], ReferenceStrength.SOFT);
    // The generator's chunk data, so trees see the same terrain (custom bakers, offsets) as the generated world
    private final BiFunction<Integer, Integer, CompletableFuture<CachedChunkData>> chunkData;
    int yOffset;
    boolean generateTrees; // Should Trees be added to the Terrain
    String surface;
    CustomBiomeProvider customBiomeProvider;
    boolean landCoverEnabled;
    List<LandCoverType> treeLandCoverBlacklist;

    // List of Possible trees by type
    HashMap<String, ArrayList<ArrayList<TreeBlock>>> trees = new HashMap<>();


    public TreePopulator(CustomBiomeProvider customBiomeProvider, int yOffset,
                         @NonNull BiFunction<Integer, Integer, CompletableFuture<CachedChunkData>> chunkData) {
        this.customBiomeProvider = customBiomeProvider;
        this.chunkData = chunkData;
        this.yOffset = yOffset;
        this.generateTrees = Terraplusminus.config.getBoolean(Properties.GENERATE_TREES);
        this.surface = Terraplusminus.config.getString("surface_material");
        this.landCoverEnabled = Terraplusminus.config.getBoolean(Properties.LAND_COVER_ENABLED, true);
        this.treeLandCoverBlacklist = loadTreeLandCoverBlacklist();


        // Load Trees from customTrees.json
        JsonObject treeTypes = getJSONObject();
        final TreeLoadingStatistics stats = new TreeLoadingStatistics();
        treeTypes.entrySet().forEach(treeTypeEntry -> {
            final String treeType = treeTypeEntry.getKey();
            final JsonObject treeSizeVariants = treeTypeEntry.getValue().getAsJsonObject();
            stats.familyCount++;
            Terraplusminus.instance.getComponentLogger().debug("Loading tree family {} with {} size variants", treeType, treeSizeVariants.size());

            this.trees.put(treeType, new ArrayList<>());

            treeSizeVariants.entrySet().forEach(variantEntry -> {
                final String sizeName = variantEntry.getKey();  // s, m, l, ...
                final JsonObject treeVariants = variantEntry.getValue().getAsJsonObject();
                Terraplusminus.instance.getComponentLogger().trace("Loading trees of family {} and size {} with {} variants", treeType, sizeName, treeVariants.size());

                treeVariants.entrySet().forEach(treeEntry -> {
                    final String treeName = treeEntry.getKey();
                    final JsonObject treeConfig = treeEntry.getValue().getAsJsonObject();
                    Terraplusminus.instance.getComponentLogger().trace("Loading tree variant {} of size {} and family {}", treeName, sizeName, treeType);

                    stats.totalVariantCount++;
                    ArrayList<TreeBlock> treeBlocks = new ArrayList<>();

                    treeConfig.get("blocks").getAsJsonArray().forEach(treeBlockElement -> {

                        JsonObject treeBlock = treeBlockElement.getAsJsonObject();
                        treeBlocks.add(new TreeBlock(treeBlock.get("x").getAsInt(), treeBlock.get("y").getAsInt(), treeBlock.get("z").getAsInt(), Material.getMaterial(treeBlock.get("material").getAsString())));

                    });

                    trees.get(treeTypeEntry.getKey()).add(treeBlocks);

                });

            });

        });
        Terraplusminus.instance.getComponentLogger().info("Loaded {} custom trees from {} families", stats.totalVariantCount, stats.familyCount);

    }

    public void populate(@NonNull WorldInfo worldInfo, @NonNull Random random, int x, int z, @NonNull LimitedRegion limitedRegion) {
        World world = Bukkit.getWorld(worldInfo.getName());
        if (generateTrees && world != null) {
            try {
                CachedChunkData data = this.chunkData.apply(x, z).get();
                ChunkTerrain terrain = new ChunkTerrain(data);

                byte[] treeCover = data.getCustom(EarthGeneratorPipelines.KEY_DATA_TREE_COVER, TreeCoverBaker.FALLBACK_TREE_DENSITY);
                LandCoverBaker.BakedLandCover bakedLandCover = this.landCoverEnabled ? LandCoverBaker.BakedLandCover.of(data) : null;
                byte[] landCover = bakedLandCover != null ? bakedLandCover.types() : null;
                byte[] rng = RNG_CACHE.get();
                BakedStructures structures = BakedStructures.of(data);

                for (int i = 0, dx = 0; dx < 16 >> 1; dx++) {
                    for (int dz = 0; dz < 16 >> 1; dz++, i++) {
                        if ((rng[i] & 0xFF) < (treeCover[(0)] & 0xFF)) {
                            random.nextBytes(rng);

                            int valueX = random.nextInt(15) + 1; // Depending on the size of the tree this should be changed
                            int valueZ = random.nextInt(15) + 1;
                            int groundY = 0;
                            int waterY = 0;
                            BlockState state = data.surfaceBlock(0, 0);

                            try {
                                groundY = terrain.groundHeight(valueX, valueZ);
                                waterY = data.waterHeight(valueX, valueZ);
                                state = data.surfaceBlock(valueX, valueZ);
                            } catch (IndexOutOfBoundsException e) {
                                Terraplusminus.instance.getComponentLogger().warn(
                                        "Chunk boundary overflow when attempting to generate a tree at chunk {}/{}",
                                        x, z
                                );
                            }

                            if (groundY < waterY) {
                                return;
                            }

                            if (this.isLandCoverBlacklisted(landCover, valueX, valueZ)) {
                                continue;
                            }

                            // no trees through bridge decks or inside tunnels and galleries
                            if (structures != null && structures.has(valueX, valueZ)) {
                                continue;
                            }

                            Location loc = new Location(world, valueX + x * 16, groundY + 1 + yOffset, valueZ + z * 16); // is offset missing?
                            if (groundY + yOffset < world.getMaxHeight() - 35 && groundY + yOffset > world.getMinHeight() && state == null) {
                                switch ((int) customBiomeProvider.getBiome()) {
                                    case 4, 6, 17: // desert and savanna
                                        generateCustomTree(limitedRegion, loc, "savanna");
                                        break;
                                    case 14, 15: // flower forest
                                        generateCustomTree(limitedRegion, loc, "oak", "birch");
                                        break;
                                    case 27: // taiga
                                        generateCustomTree(limitedRegion, loc, "spruce");
                                        break;
                                    case 28, 29, 30: // snowy regions
                                        // TODO: trees with snow
                                        break;
                                    default:
                                        generateCustomTree(limitedRegion, loc, "oak", "birch");
                                        break;
                                }
                            }
                        }
                    }
                }


            } catch (InterruptedException | ExecutionException e) {
                Terraplusminus.instance.getComponentLogger().warn(
                        "Exception when generating trees in chunk {}/{} in world {}",
                        x, z,
                        worldInfo.getName(),
                        e
                );
            }
        }
    }

    public void generateCustomTree(LimitedRegion limitedRegion, Location loc, String... types) {

        ArrayList<ArrayList<TreeBlock>> trees = new ArrayList<>();
        for (String type : types) {
            trees.addAll(this.trees.get(type));
        }

        // Random Tree
        if (trees.isEmpty()) return;

        int randTree = (new Random()).nextInt(trees.size());
        if (randTree > trees.size() - 1) randTree = trees.size() - 1;
        ArrayList<TreeBlock> tree = trees.get(randTree);

        int originX = loc.getBlockX();
        int originY = loc.getBlockY();
        int originZ = loc.getBlockZ();


        // Rotate Tree Randomly
        Random rand = new Random();
        int angle = rand.nextInt(4) * 90;

        // Place Tree
        for (TreeBlock block : tree) {
            int x = block.getX();
            int z = block.getZ();
            if (angle == 90) {
                int temp = x;
                x = -z;
                z = temp;
            } else if (angle == 180) {
                x = -x;
                z = -z;
            } else if (angle == 270) {
                int temp = x;
                x = z;
                z = -temp;
            }
            limitedRegion.setType(originX + x, originY + block.getY(), originZ + z, block.getMaterial());
        }
    }

    public JsonObject getJSONObject() {
        InputStream is = getClass().getClassLoader().getResourceAsStream("assets/terraplusminus/data/customTrees.json");

        JsonReader reader;
        assert is != null;
        reader = new JsonReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        JsonElement jsonElement = JsonParser.parseReader(reader);
        JsonObject jsonObject = jsonElement.getAsJsonObject();
        return jsonObject.get("trees").getAsJsonObject();
    }

    private static class TreeLoadingStatistics {
        int familyCount = 0;
        int totalVariantCount = 0;
    }

    private boolean isLandCoverBlacklisted(byte[] landCover, int x, int z) {
        if (landCover == null || this.treeLandCoverBlacklist.isEmpty()) {
            return false;
        }
        LandCoverType type = LandCoverType.values()[landCover[x * 16 + z] & 0xFF];
        return this.treeLandCoverBlacklist.contains(type);
    }

    private List<LandCoverType> loadTreeLandCoverBlacklist() {
        List<?> raw = Terraplusminus.config.getList(Properties.TREE_LAND_COVER_BLACKLIST);
        if (raw == null) return List.of();
        List<LandCoverType> blacklist = new ArrayList<>();
        for (Object entry : raw) {
            LandCoverType type = LandCoverType.fromName(String.valueOf(entry));
            if (type != LandCoverType.UNKNOWN) {
                blacklist.add(type);
            }
        }
        return blacklist;
    }

}