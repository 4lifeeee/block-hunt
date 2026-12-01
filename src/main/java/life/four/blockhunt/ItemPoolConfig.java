package life.four.blockhunt;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public final class ItemPoolConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final EnumMap<Difficulty, List<String>> pools = new EnumMap<>(Difficulty.class);

    public static ItemPoolConfig load() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve("blockhunt/item_pools.json");
        ItemPoolConfig config = defaults();
        try {
            Files.createDirectories(path.getParent());
            if (Files.notExists(path)) {
                try (Writer writer = Files.newBufferedWriter(path)) { GSON.toJson(config, writer); }
            } else {
                try (Reader reader = Files.newBufferedReader(path)) {
                    ItemPoolConfig loaded = GSON.fromJson(reader, ItemPoolConfig.class);
                    if (loaded != null && loaded.pools != null) config = loaded;
                }
            }
        } catch (IOException | RuntimeException e) {
            BlockHuntMod.LOGGER.error("Could not read item pools; using defaults", e);
        }
        config.restoreInvalidTiers();
        return config;
    }

    public List<Item> items(Difficulty difficulty) {
        List<String> ids = pools.getOrDefault(difficulty, List.of());
        LinkedHashSet<Item> valid = new LinkedHashSet<>();
        for (String raw : ids) {
            if (raw == null) continue;
            Identifier id = Identifier.tryParse(raw);
            if (id == null || !Registries.ITEM.containsId(id)) continue;
            Item item = Registries.ITEM.get(id);
            if (item != Items.AIR && item != Items.BARRIER && item != Items.COMMAND_BLOCK
                    && item != Items.CHAIN_COMMAND_BLOCK && item != Items.REPEATING_COMMAND_BLOCK
                    && item != Items.STRUCTURE_VOID && item != Items.STRUCTURE_BLOCK && item != Items.JIGSAW
                    && item != Items.LIGHT && item != Items.BEDROCK && item != Items.DEBUG_STICK) valid.add(item);
        }
        return List.copyOf(valid);
    }

    private void restoreInvalidTiers() {
        ItemPoolConfig fallback = defaults();
        for (Difficulty difficulty : List.of(Difficulty.EASY, Difficulty.NORMAL, Difficulty.HARD, Difficulty.EXTREME)) {
            if (pools.get(difficulty) != null && items(difficulty).size() >= 3) continue;
            BlockHuntMod.LOGGER.warn("Block Hunt pool {} needs at least 3 valid items. Using built-in pool for this tier.", difficulty);
            pools.put(difficulty, fallback.pools.get(difficulty));
        }
    }

    private static ItemPoolConfig defaults() {
        ItemPoolConfig c = new ItemPoolConfig();
        c.pools.put(Difficulty.EASY, list(
                "dirt", "sand", "glass", "torch", "crafting_table", "apple", "oak_log", "coal", "bread",
                "cobblestone", "stone", "stick", "chest", "furnace", "oak_planks", "flint", "clay_ball",
                "white_wool", "leather", "bone", "string", "feather", "egg", "sugar_cane", "pumpkin",
                "wheat", "bowl", "ladder", "oak_boat", "charcoal", "paper", "flower_pot", "painting"));
        c.pools.put(Difficulty.NORMAL, list(
                "iron_ingot", "compass", "bucket", "bookshelf", "gold_ingot", "anvil", "shield", "redstone",
                "clock", "shears", "bow", "crossbow", "iron_pickaxe", "minecart", "hopper", "piston",
                "observer", "repeater", "map", "cake", "cookie", "book", "lantern", "campfire",
                "honey_bottle", "slime_ball", "name_tag", "saddle", "amethyst_shard", "copper_block",
                "spyglass", "scaffolding", "tnt", "dispenser", "cauldron", "lead"));
        c.pools.put(Difficulty.HARD, list(
                "diamond", "obsidian", "golden_apple", "enchanting_table", "ender_pearl", "blaze_rod",
                "ender_eye", "ghast_tear", "brewing_stand", "diamond_pickaxe", "ancient_debris", "crying_obsidian",
                "shulker_shell", "heart_of_the_sea", "trident", "totem_of_undying", "music_disc_13",
                "experience_bottle", "magma_cream", "phantom_membrane", "rabbit_foot", "turtle_scute",
                "sponge", "diamond_horse_armor", "ender_chest", "diamond_block", "emerald_block", "nether_wart",
                "glowstone", "nautilus_shell", "prismarine_crystals", "dragon_breath"));
        c.pools.put(Difficulty.EXTREME, list(
                "netherite_ingot", "elytra", "nether_star", "dragon_egg", "beacon", "netherite_block",
                "netherite_upgrade_smithing_template", "silence_armor_trim_smithing_template", "heavy_core",
                "enchanted_golden_apple", "conduit", "dragon_head", "netherite_sword", "netherite_pickaxe"));
        return c;
    }

    private static List<String> list(String... paths) {
        return Arrays.stream(paths).map(path -> "minecraft:" + path).toList();
    }
}
