package life.four.blockhunt;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.WorldSavePath;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

public final class WorldData {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type TYPE = new TypeToken<WorldData>() {}.getType();

    public Difficulty difficulty = Difficulty.NORMAL;
    public boolean pvp = true;
    public boolean compass = false;
    public Map<String, Integer> wins = new HashMap<>();

    public static WorldData load(MinecraftServer server) {
        Path path = path(server);
        if (Files.notExists(path)) return new WorldData();
        try (Reader reader = Files.newBufferedReader(path)) {
            WorldData data = GSON.fromJson(reader, TYPE);
            return data == null ? new WorldData() : data;
        } catch (IOException | RuntimeException e) {
            BlockHuntMod.LOGGER.error("Could not load per-world Block Hunt data", e);
            return new WorldData();
        }
    }

    public void save(MinecraftServer server) {
        Path path = path(server);
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(path)) { GSON.toJson(this, writer); }
        } catch (IOException e) {
            BlockHuntMod.LOGGER.error("Could not save per-world Block Hunt data", e);
        }
    }

    private static Path path(MinecraftServer server) {
        return server.getSavePath(WorldSavePath.ROOT).resolve("data/blockhunt.json");
    }
}
