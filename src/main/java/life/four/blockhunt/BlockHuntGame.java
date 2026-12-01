package life.four.blockhunt;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LodestoneTrackerComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.ClearTitleS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.GlobalPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import org.joml.Vector3f;

import java.util.*;
import java.util.stream.Collectors;

public final class BlockHuntGame {
    public enum Phase { IDLE, COUNTDOWN, ACTIVE, FINISHED }

    private static final Gson GSON = new GsonBuilder().create();
    private final MinecraftServer server;
    private final ItemPoolConfig pools;
    private final WorldData data;
    private final LinkedHashSet<UUID> selected = new LinkedHashSet<>();
    private final LinkedHashSet<UUID> participants = new LinkedHashSet<>();
    private final Map<UUID, String> participantNames = new HashMap<>();
    private final Map<UUID, Vec3d> startPositions = new HashMap<>();
    private final Map<UUID, boolean[]> progress = new HashMap<>();
    private final Map<UUID, Confirmation> confirmations = new HashMap<>();
    private final List<Item> goals = new ArrayList<>(3);
    private List<Item> lastGoals = List.of();
    private long roundRevision;
    private boolean customSelection;
    private Phase phase = Phase.IDLE;
    private long elapsedTicks;
    private int countdownTicks;
    private RegistryKey<World> startWorld = World.OVERWORLD;
    private double startX, startY, startZ;
    private float startYaw, startPitch;
    private boolean stateDirty = true;
    private Boolean previousKeepInventory;

    public BlockHuntGame(MinecraftServer server) {
        this.server = server;
        this.pools = ItemPoolConfig.load();
        this.data = WorldData.load(server);
    }

    public WorldData data() { return data; }
    public Phase phase() { return phase; }
    public boolean isRunning() { return phase == Phase.COUNTDOWN || phase == Phase.ACTIVE; }
    public boolean pvpAllowed(ServerPlayerEntity attacker, ServerPlayerEntity victim) {
        return !isRunning() || data.pvp || !isParticipant(attacker.getUuid()) || !isParticipant(victim.getUuid());
    }
    public boolean isParticipant(UUID uuid) { return participants.contains(uuid); }

    public boolean isOrganizer(ServerPlayerEntity player) {
        return player.hasPermissionLevel(2) || server.isHost(player.getGameProfile());
    }

    private List<ServerPlayerEntity> selectedOnline() {
        return server.getPlayerManager().getPlayerList().stream()
                .filter(p -> !customSelection || selected.contains(p.getUuid()))
                .filter(p -> ServerPlayNetworking.canSend(p, BlockHuntNetworking.StatePayload.ID))
                .toList();
    }

    public void requestConfirmation(ServerPlayerEntity organizer, boolean restart, boolean menu) {
        if (!isOrganizer(organizer)) {
            organizer.sendMessage(Text.translatable("blockhunt.error.permission").formatted(Formatting.RED));
            return;
        }
        if (isRunning() && !restart) {
            organizer.sendMessage(Text.translatable("blockhunt.error.running").formatted(Formatting.RED));
            return;
        }
        List<UUID> roster = selectedOnline().stream().map(ServerPlayerEntity::getUuid).toList();
        confirmations.put(organizer.getUuid(), new Confirmation(server.getTicks() + 300, restart, roundRevision,
                data.difficulty, roster));
        if (menu) {
            organizer.sendMessage(Text.translatable("blockhunt.confirm.warning").formatted(Formatting.YELLOW));
            return;
        }
        String command = restart ? "/blockhunt restart confirm" : "/blockhunt start confirm";
        Text confirm = Text.translatable("blockhunt.confirm.button")
                .formatted(Formatting.RED, Formatting.BOLD)
                .styled(style -> style.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command)));
        organizer.sendMessage(Text.translatable("blockhunt.confirm.warning").append(" ")
                .formatted(Formatting.YELLOW).append(confirm));
    }

    public boolean confirmCommand(ServerPlayerEntity organizer, boolean restart) {
        Confirmation confirmation = confirmations.remove(organizer.getUuid());
        List<ServerPlayerEntity> roster = selectedOnline();
        if (confirmation == null || confirmation.expiresAt < server.getTicks() || confirmation.restart != restart
                || confirmation.revision != roundRevision || confirmation.difficulty != data.difficulty
                || !confirmation.roster.equals(roster.stream().map(ServerPlayerEntity::getUuid).toList())) {
            organizer.sendMessage(Text.translatable("blockhunt.confirm.expired").formatted(Formatting.RED));
            return false;
        }
        return beginRound(organizer, restart, roster);
    }

    private boolean beginRound(ServerPlayerEntity organizer, boolean restart, List<ServerPlayerEntity> onlineSelected) {
        if (!isOrganizer(organizer)) return false;
        if (isRunning() && !restart) return false;
        if (onlineSelected.size() < 2) {
            organizer.sendMessage(Text.translatable("blockhunt.error.min_players").formatted(Formatting.RED));
            return false;
        }
        List<Item> nextGoals;
        try {
            nextGoals = chooseGoals(restart);
        } catch (IllegalArgumentException e) {
            organizer.sendMessage(Text.translatable("blockhunt.round.no_alternative").formatted(Formatting.RED));
            return false;
        }
        if (isRunning()) stop(Text.translatable("blockhunt.round.restarted"));
        roundRevision++;

        previousKeepInventory = server.getGameRules().getBoolean(GameRules.KEEP_INVENTORY);
        server.getGameRules().get(GameRules.KEEP_INVENTORY).set(false, server);

        goals.clear();
        goals.addAll(nextGoals);
        lastGoals = nextGoals;
        participants.clear();
        participantNames.clear();
        onlineSelected.forEach(p -> {
            participants.add(p.getUuid());
            participantNames.put(p.getUuid(), p.getName().getString());
        });
        progress.clear();
        participants.forEach(uuid -> progress.put(uuid, new boolean[3]));

        ServerWorld world = organizer.getServerWorld();
        startWorld = world.getRegistryKey();
        startX = organizer.getX();
        startY = organizer.getY();
        startZ = organizer.getZ();
        startYaw = organizer.getYaw();
        startPitch = organizer.getPitch();

        startPositions.clear();
        for (int i = 0; i < onlineSelected.size(); i++) {
            ServerPlayerEntity player = onlineSelected.get(i);
            Vec3d position = findStartPosition(player, world, i, onlineSelected.size());
            startPositions.put(player.getUuid(), position);
            preparePlayer(player, world, position);
        }
        elapsedTicks = 0;
        countdownTicks = 100;
        phase = Phase.COUNTDOWN;
        showCountdown(5);
        stateDirty = true;
        broadcastState();
        return true;
    }

    private Vec3d findStartPosition(ServerPlayerEntity player, ServerWorld world, int index, int total) {
        double angle = Math.toRadians(startYaw) + index * Math.TAU / total;
        for (double radius : new double[]{1.6, 2.6, 3.5}) {
            for (int turn = 0; turn < 8; turn++) {
                double candidate = angle + turn * Math.TAU / 8;
                double x = startX + Math.cos(candidate) * radius;
                double z = startZ + Math.sin(candidate) * radius;
                for (double dy : new double[]{0, 1, -1, 2, -2}) {
                    double y = startY + dy;
                    BlockPos floor = BlockPos.ofFloored(x, y - 0.1, z);
                    if (!world.getBlockState(floor).isSideSolidFullSquare(world, floor, Direction.UP)) continue;
                    Vec3d position = new Vec3d(x, y, z);
                    if (startPositions.values().stream().anyMatch(other -> other.squaredDistanceTo(position) < 1.0)) continue;
                    if (world.isSpaceEmpty(player, player.getBoundingBox().offset(x - player.getX(), y - player.getY(), z - player.getZ()))) {
                        return position;
                    }
                }
            }
        }
        return new Vec3d(startX, startY, startZ);
    }

    private void preparePlayer(ServerPlayerEntity player, ServerWorld world, Vec3d position) {
        player.stopRiding();
        player.currentScreenHandler.setCursorStack(ItemStack.EMPTY);
        player.closeHandledScreen();
        player.getInventory().clear();
        player.clearStatusEffects();
        player.setHealth(player.getMaxHealth());
        player.getHungerManager().setFoodLevel(20);
        player.getHungerManager().setSaturationLevel(5.0f);
        player.getHungerManager().setExhaustion(0);
        player.changeGameMode(GameMode.SURVIVAL);
        teleportToStart(player, world, position);
        player.setVelocity(0, 0, 0);
        player.fallDistance = 0;
        if (data.compass) player.getInventory().insertStack(createTracker(player));
    }

    private void teleportToStart(ServerPlayerEntity player, ServerWorld world, Vec3d position) {
        player.teleport(world, position.x, position.y, position.z, startYaw, startPitch);
    }

    private List<Item> chooseGoals(boolean restart) {
        EnumMap<Difficulty, List<Item>> available = new EnumMap<>(Difficulty.class);
        for (Difficulty tier : List.of(Difficulty.EASY, Difficulty.NORMAL, Difficulty.HARD, Difficulty.EXTREME)) {
            available.put(tier, pools.items(tier));
        }
        return GoalPicker.pick(data.difficulty, available, new Random(), restart ? lastGoals : List.of());
    }

    public void tick() {
        confirmations.entrySet().removeIf(e -> e.getValue().expiresAt < server.getTicks());
        if (phase == Phase.COUNTDOWN) {
            freezeParticipants();
            countdownTicks--;
            if (countdownTicks % 20 == 0 && countdownTicks > 0) showCountdown(countdownTicks / 20);
            if (countdownTicks <= 0) activate();
            if (server.getTicks() % 10 == 0 || stateDirty) broadcastState();
            return;
        }
        if (phase != Phase.ACTIVE) {
            if (stateDirty) broadcastState();
            return;
        }

        elapsedTicks++;
        updateCompasses();
        List<ServerPlayerEntity> winners = new ArrayList<>();
        for (UUID uuid : participants) {
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(uuid);
            if (player == null) continue;
            boolean[] old = progress.computeIfAbsent(uuid, ignored -> new boolean[3]);
            boolean changed = false;
            for (int i = 0; i < goals.size(); i++) {
                Item goal = goals.get(i);
                boolean now = player.isAlive() && containsTarget(player, goal);
                if (old[i] != now) {
                    old[i] = now;
                    changed = true;
                    if (now) {
                        playTo(player, SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.25f);
                        Text discovery = Text.translatable("blockhunt.chat.found", player.getName(), goal.getDefaultStack().getName());
                        forOnlineParticipant(recipient -> recipient.sendMessage(discovery, false));
                    }
                }
            }
            if (changed) stateDirty = true;
            if (old[0] && old[1] && old[2]) winners.add(player);
        }
        if (!winners.isEmpty()) finish(winners);
        else if (server.getTicks() % 10 == 0 || stateDirty) broadcastState();
    }

    private boolean containsTarget(ServerPlayerEntity player, Item target) {
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (!stack.isEmpty() && stack.isOf(target) && !isTracker(stack)) return true;
        }
        return false;
    }

    private void freezeParticipants() {
        ServerWorld world = server.getWorld(startWorld);
        if (world == null) return;
        forOnlineParticipant(player -> {
            Vec3d position = startPositions.get(player.getUuid());
            if (player.getServerWorld() != world || player.squaredDistanceTo(position) > 0.0001) {
                teleportToStart(player, world, position);
            }
            player.setVelocity(0, 0, 0);
            player.fallDistance = 0;
        });
    }

    private void showCountdown(int number) {
        forOnlineParticipant(player -> {
            if (number == 5) player.networkHandler.sendPacket(new ClearTitleS2CPacket(true));
            player.networkHandler.sendPacket(new TitleFadeS2CPacket(0, 21, 0));
            player.networkHandler.sendPacket(new TitleS2CPacket(Text.literal(Integer.toString(number)).formatted(Formatting.GOLD, Formatting.BOLD)));
            playTo(player, SoundEvents.BLOCK_NOTE_BLOCK_HAT.value(), 0.8f, 1.0f);
        });
    }

    private void activate() {
        phase = Phase.ACTIVE;
        elapsedTicks = 0;
        forOnlineParticipant(player -> {
            player.networkHandler.sendPacket(new TitleFadeS2CPacket(2, 28, 10));
            player.networkHandler.sendPacket(new TitleS2CPacket(Text.translatable("blockhunt.hunt_started").formatted(Formatting.GREEN, Formatting.BOLD)));
            playTo(player, SoundEvents.BLOCK_NOTE_BLOCK_PLING.value(), 1.0f, 1.35f);
        });
        stateDirty = true;
        broadcastState();
    }

    private void finish(List<ServerPlayerEntity> winners) {
        if (phase != Phase.ACTIVE) return;
        phase = Phase.FINISHED;
        String joined = winners.stream().map(p -> p.getName().getString()).collect(Collectors.joining(", "));
        for (ServerPlayerEntity winner : winners) {
            data.wins.merge(winner.getUuidAsString(), 1, Integer::sum);
            spawnFireworks(winner);
        }
        data.save(server);
        restoreGameRules();
        Text title = winners.size() == 1
                ? Text.translatable("blockhunt.winner", joined)
                : Text.translatable("blockhunt.tie", joined);
        forOnlineParticipant(player -> {
            player.networkHandler.sendPacket(new TitleFadeS2CPacket(4, 65, 15));
            player.networkHandler.sendPacket(new SubtitleS2CPacket(Text.literal(joined).formatted(Formatting.YELLOW)));
            player.networkHandler.sendPacket(new TitleS2CPacket(Text.translatable(
                    winners.size() == 1 ? "blockhunt.result.single" : "blockhunt.result.tie")
                    .formatted(Formatting.GOLD, Formatting.BOLD)));
            playTo(player, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
            player.sendMessage(summary(title), false);
        });
        stateDirty = true;
        broadcastState();
    }

    private Text summary(Text title) {
        Text result = Text.literal("\n✦ ").formatted(Formatting.GOLD).append(title).append(Text.literal(" — " + formatTime(elapsedTicks) + "\n"));
        for (UUID uuid : participants) {
            String name = participantNames.get(uuid);
            boolean[] bits = progress.getOrDefault(uuid, new boolean[3]);
            result = result.copy().append(Text.literal("  " + name + ": " + count(bits) + "/3\n").formatted(Formatting.GRAY));
        }
        return result;
    }

    private void spawnFireworks(ServerPlayerEntity player) {
        ServerWorld world = player.getServerWorld();
        for (int i = 0; i < 5; i++) {
            double x = player.getX() + (i - 2) * 1.15;
            double y = player.getY() + 3.1 + (i % 2) * 0.7;
            double z = player.getZ() + ((i & 1) == 0 ? 1.8 : -1.8);
            world.spawnParticles(new DustParticleEffect(new Vector3f(1.0f, 0.31f, 0.80f), 0.95f),
                    x, y, z, 18, 0.55, 0.55, 0.55, 0.15);
            world.spawnParticles(new DustParticleEffect(new Vector3f(1.0f, 0.84f, 0.0f), 0.95f),
                    x, y, z, 18, 0.55, 0.55, 0.55, 0.15);
            world.spawnParticles(ParticleTypes.FIREWORK, x, y, z, 13, 0.6, 0.6, 0.6, 0.12);
        }
        world.playSound(null, player.getX(), player.getY() + 2, player.getZ(),
                SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.2f, 1.0f);
        world.playSound(null, player.getX(), player.getY() + 2, player.getZ(),
                SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 1.0f, 1.15f);
    }

    private static void playTo(ServerPlayerEntity player, SoundEvent sound, float volume, float pitch) {
        player.networkHandler.sendPacket(new PlaySoundS2CPacket(RegistryEntry.of(sound), SoundCategory.PLAYERS,
                player.getX(), player.getY(), player.getZ(), volume, pitch, player.getRandom().nextLong()));
    }

    public void stop(Text reason) {
        if (phase == Phase.IDLE) return;
        roundRevision++;
        restoreGameRules();
        forOnlineParticipant(player -> player.networkHandler.sendPacket(new ClearTitleS2CPacket(true)));
        phase = Phase.IDLE;
        elapsedTicks = 0;
        countdownTicks = 0;
        goals.clear();
        progress.clear();
        participants.clear();
        participantNames.clear();
        startPositions.clear();
        server.getPlayerManager().broadcast(reason.copy().formatted(Formatting.YELLOW), false);
        stateDirty = true;
        broadcastState();
    }

    private void restoreGameRules() {
        if (previousKeepInventory != null) {
            server.getGameRules().get(GameRules.KEEP_INVENTORY).set(previousKeepInventory, server);
            previousKeepInventory = null;
        }
    }

    public void onJoin(ServerPlayerEntity player) {
        if (isRunning() && participants.contains(player.getUuid())) {
            player.sendMessage(Text.translatable("blockhunt.round.rejoined").formatted(Formatting.GREEN));
        }
        refreshRoster();
    }

    public void onDisconnect(ServerPlayerEntity player) {
        confirmations.remove(player.getUuid());
        refreshRoster();
    }

    public void refreshRoster() { stateDirty = true; }

    public boolean blocksInteraction(ServerPlayerEntity player) {
        return phase == Phase.COUNTDOWN && participants.contains(player.getUuid());
    }

    public void handleAction(ServerPlayerEntity player, String action) {
        if (!isOrganizer(player)) return;
        try {
            if (action.startsWith("player:")) {
                if (isRunning()) return;
                UUID uuid = UUID.fromString(action.substring(7));
                if (server.getPlayerManager().getPlayer(uuid) == null) return;
                if (!customSelection) {
                    selectedOnline().forEach(online -> selected.add(online.getUuid()));
                    customSelection = true;
                }
                if (!selected.remove(uuid)) selected.add(uuid);
            } else switch (action) {
                case "difficulty" -> { if (!isRunning()) data.difficulty = data.difficulty.next(); }
                case "pvp" -> data.pvp = !data.pvp;
                case "compass" -> { if (!isRunning()) data.compass = !data.compass; }
                case "prepare:start", "prepare:rematch" -> { requestConfirmation(player, action.endsWith("rematch"), true); return; }
                case "confirm:start", "confirm:rematch" -> { confirmCommand(player, action.endsWith("rematch")); return; }
                case "cancel" -> { confirmations.remove(player.getUuid()); return; }
                case "stop" -> { stop(Text.translatable("blockhunt.round.stopped")); return; }
                case "resetstats" -> data.wins.clear();
                default -> { return; }
            }
            data.save(server);
            broadcastState();
        } catch (IllegalArgumentException e) {
            BlockHuntMod.LOGGER.warn("Invalid Block Hunt menu action: {}", action);
        }
    }

    public void setDifficulty(Difficulty difficulty) { if (!isRunning()) { data.difficulty = difficulty; data.save(server); broadcastState(); } }
    public void setPvp(boolean value) { data.pvp = value; data.save(server); broadcastState(); }
    public void setCompass(boolean value) { if (!isRunning()) { data.compass = value; data.save(server); broadcastState(); } }
    public void resetStats() { data.wins.clear(); data.save(server); broadcastState(); }

    public void shutdown() {
        restoreGameRules();
        data.save(server);
    }

    public void sendMenu(ServerPlayerEntity player) {
        if (!isOrganizer(player)) {
            player.sendMessage(Text.translatable("blockhunt.error.permission").formatted(Formatting.RED));
            return;
        }
        if (!ServerPlayNetworking.canSend(player, BlockHuntNetworking.OpenMenuPayload.ID)) return;
        ServerPlayNetworking.send(player, new BlockHuntNetworking.OpenMenuPayload(GSON.toJson(snapshot(player))));
    }

    private void broadcastState() {
        server.getPlayerManager().getPlayerList().forEach(this::sendState);
        stateDirty = false;
    }

    private void sendState(ServerPlayerEntity player) {
        if (!ServerPlayNetworking.canSend(player, BlockHuntNetworking.StatePayload.ID)) return;
        ServerPlayNetworking.send(player, new BlockHuntNetworking.StatePayload(GSON.toJson(snapshot(player))));
    }

    private GameSnapshot snapshot(ServerPlayerEntity viewer) {
        List<String> visibleGoals = (phase == Phase.ACTIVE || phase == Phase.FINISHED) && isParticipant(viewer.getUuid())
                ? goals.stream().map(item -> Registries.ITEM.getId(item).toString()).toList() : List.of();
        List<GameSnapshot.PlayerRow> rows = participants.stream().map(uuid -> {
            ServerPlayerEntity online = server.getPlayerManager().getPlayer(uuid);
            String name = participantNames.get(uuid);
            return new GameSnapshot.PlayerRow(uuid.toString(), name, count(progress.getOrDefault(uuid, new boolean[3])),
                    data.wins.getOrDefault(uuid.toString(), 0), online != null);
        }).toList();
        List<GameSnapshot.OnlineRow> online = server.getPlayerManager().getPlayerList().stream()
                .filter(p -> ServerPlayNetworking.canSend(p, BlockHuntNetworking.StatePayload.ID))
                .map(p -> new GameSnapshot.OnlineRow(p.getUuidAsString(), p.getName().getString(), !customSelection || selected.contains(p.getUuid()),
                        data.wins.getOrDefault(p.getUuidAsString(), 0))).toList();
        boolean[] own = progress.getOrDefault(viewer.getUuid(), new boolean[3]);
        List<Boolean> ownGoals = List.of(own[0], own[1], own[2]);
        return new GameSnapshot(phase.name(), elapsedTicks, Math.max(0, (countdownTicks + 19) / 20), visibleGoals,
                ownGoals, rows, online, data.difficulty.name(), data.pvp, data.compass, isOrganizer(viewer));
    }

    private void updateCompasses() {
        if (!data.compass || server.getTicks() % 10 != 0) return;
        forOnlineParticipant(player -> {
            ServerPlayerEntity nearest = nearestOpponent(player);
            Optional<GlobalPos> pos = Optional.ofNullable(nearest)
                    .map(other -> GlobalPos.create(other.getWorld().getRegistryKey(), other.getBlockPos()));
            for (int i = 0; i < player.getInventory().size(); i++) {
                ItemStack stack = player.getInventory().getStack(i);
                if (isTracker(stack)) {
                    boolean owned = stack.getOrDefault(DataComponentTypes.CUSTOM_DATA, NbtComponent.DEFAULT)
                            .copyNbt().getString("blockhunt_owner").equals(player.getUuidAsString());
                    stack.set(DataComponentTypes.LODESTONE_TRACKER, new LodestoneTrackerComponent(owned ? pos : Optional.empty(), false));
                }
            }
        });
    }

    private ServerPlayerEntity nearestOpponent(ServerPlayerEntity player) {
        ServerPlayerEntity nearest = null;
        double distance = Double.MAX_VALUE;
        for (UUID uuid : participants) {
            ServerPlayerEntity other = server.getPlayerManager().getPlayer(uuid);
            if (other == null || other == player || other.getWorld() != player.getWorld() || !other.isAlive()) continue;
            double next = player.squaredDistanceTo(other);
            if (next < distance) { distance = next; nearest = other; }
        }
        return nearest;
    }

    private static ItemStack createTracker(ServerPlayerEntity player) {
        ItemStack stack = new ItemStack(Items.COMPASS);
        stack.set(DataComponentTypes.CUSTOM_NAME, Text.translatable("blockhunt.tracker").formatted(Formatting.LIGHT_PURPLE));
        NbtCompound nbt = new NbtCompound();
        nbt.putBoolean("blockhunt_tracker", true);
        nbt.putString("blockhunt_owner", player.getUuidAsString());
        stack.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(nbt));
        return stack;
    }

    private static boolean isTracker(ItemStack stack) {
        NbtComponent data = stack.getOrDefault(DataComponentTypes.CUSTOM_DATA, NbtComponent.DEFAULT);
        return data.contains("blockhunt_tracker");
    }

    private void forOnlineParticipant(java.util.function.Consumer<ServerPlayerEntity> action) {
        for (UUID uuid : participants) {
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(uuid);
            if (player != null) action.accept(player);
        }
    }

    private static int count(boolean[] states) { int n = 0; for (boolean state : states) if (state) n++; return n; }
    private static String formatTime(long ticks) { long seconds = ticks / 20; return "%02d:%02d".formatted(seconds / 60, seconds % 60); }
    private record Confirmation(long expiresAt, boolean restart, long revision, Difficulty difficulty, List<UUID> roster) {}
}
