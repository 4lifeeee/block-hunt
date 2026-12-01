package life.four.blockhunt.qa;

import com.mojang.logging.LogUtils;
import life.four.blockhunt.BlockHuntMod;
import life.four.blockhunt.GameSnapshot;
import life.four.blockhunt.client.BlockHuntClient;
import life.four.blockhunt.client.OrganizerScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.client.tutorial.TutorialStep;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;
import net.minecraft.util.Identifier;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;
import org.slf4j.Logger;

import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public final class LanIntegration implements ClientModInitializer {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Path PORT_FILE = Path.of("..", "qa-host", "lan-port");
    private static final Path DONE_FILE = Path.of("..", "qa-host", "scenario-passed");
    private static final Path FIRST_GOALS_FILE = Path.of("..", "qa-host", "first-goals");
    private static final Path LATE_FILE = Path.of("..", "qa-host", "late-passed");
    private static final Path RANDOM_ALL_FILE = Path.of("..", "qa-host", "random-all-passed");

    private String role;
    private int stage;
    private int ticks;
    private int wait;
    private boolean finished;
    private int guestConnects;
    private boolean guestReported;
    private boolean guestSent;
    private boolean guestCaptured;
    private boolean guestReadTransferAnnouncement;
    private boolean guestRespawned;
    private boolean guestTieReported;
    private boolean guestMenuHidden;
    private List<String> firstGoals;
    private long finishTime;
    private double hostX;
    private double hostZ;
    private float healthBeforeWin;
    private CompletableFuture<Void> languageReload;
    private BlockPos randomAllPosition;
    private long randomAllTick;
    private boolean randomAllCaptured;
    private Set<UUID> existingDrops;
    private final List<String> discoveryMessages = new ArrayList<>();

    @Override
    public void onInitializeClient() {
        role = System.getProperty("blockhunt.qa");
        if (role == null) return;
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay && message.getContent() instanceof TranslatableTextContent content
                    && content.getKey().equals("blockhunt.chat.found")) {
                discoveryMessages.add(message.getString());
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        if (finished) return;
        try {
            if (++ticks >= 4_800) throw new AssertionError("scenario timeout at " + role + " step " + stage);
            if (client.currentScreen instanceof AccessibilityOnboardingScreen) {
                client.options.setAccessibilityOnboarded();
                client.setScreen(new TitleScreen());
                return;
            }
            if (wait > 0) { wait--; return; }
            switch (role) {
                case "host" -> host(client);
                case "guest" -> guest(client);
                case "late" -> late(client);
                default -> throw new AssertionError("unknown test role");
            }
        } catch (Exception | AssertionError e) {
            LOG.error("BLOCK HUNT QA FAILED (" + role + ", step " + stage + ")", e);
            finished = true;
            client.scheduleStop();
        }
    }

    private void host(MinecraftClient client) throws Exception {
        IntegratedServer server = client.getServer();
        GameSnapshot snapshot = BlockHuntClient.state();
        switch (stage) {
            case 0 -> {
                if (!(client.currentScreen instanceof TitleScreen) || client.getOverlay() != null) return;
                Files.deleteIfExists(PORT_FILE);
                Files.deleteIfExists(DONE_FILE);
                Files.deleteIfExists(FIRST_GOALS_FILE);
                Files.deleteIfExists(LATE_FILE);
                Files.deleteIfExists(RANDOM_ALL_FILE);
                configurePools(client.runDirectory.toPath());
                client.options.getGuiScale().setValue(2);
                client.options.getMaxFps().setValue(30);
                client.options.getViewDistance().setValue(6);
                client.options.getSimulationDistance().setValue(5);
                client.options.pauseOnLostFocus = false;
                client.getTutorialManager().setStep(TutorialStep.NONE);
                client.getLanguageManager().setLanguage("ru_ru");
                client.options.language = "ru_ru";
                languageReload = client.reloadResources();
                advance(30);
            }
            case 1 -> {
                if (!(client.currentScreen instanceof TitleScreen) || client.getOverlay() != null || !languageReload.isDone()) return;
                languageReload.join();
                GameRules rules = new GameRules();
                rules.get(GameRules.KEEP_INVENTORY).set(true, null);
                client.createIntegratedServerLoader().createAndStart("qa-" + System.currentTimeMillis(),
                        new LevelInfo("Block Hunt QA", GameMode.SURVIVAL, false,
                                net.minecraft.world.Difficulty.PEACEFUL, false, rules, DataConfiguration.SAFE_MODE),
                        new GeneratorOptions(29979L, true, false), WorldPresets::createDemoOptions, client.currentScreen);
                advance(1);
            }
            case 2 -> {
                if (server == null || client.player == null) return;
                int port;
                try (ServerSocket free = new ServerSocket(0)) { port = free.getLocalPort(); }
                server.setOnlineMode(false); // Local test profiles have no Mojang credentials.
                check(server.openToLan(GameMode.SURVIVAL, false, port), "open integrated world to LAN");
                Files.writeString(PORT_FILE, Integer.toString(port));
                advance(5);
            }
            case 3 -> {
                if (snapshot == null || snapshot.online().size() != 2) return;
                check(snapshot.organizer(), "LAN host can organize with cheats disabled");
                onServer(server, () -> { player(server, "HuntHost").giveItemStack(new ItemStack(Items.APPLE)); return null; });
                BlockHuntClient.send("confirm:start");
                command(client, "blockhunt start confirm");
                command(client, "blockhunt");
                advance(15);
            }
            case 4 -> {
                if (!(client.currentScreen instanceof OrganizerScreen screen)) return;
                check(snapshot.phase().equals("IDLE"), "start is blocked without server confirmation");
                check(onServer(server, () -> player(server, "HuntHost").getInventory().contains(new ItemStack(Items.APPLE))),
                        "unconfirmed start preserved the inventory");
                capture(client, "01-menu-organizatora.png");
                click(screen, "HuntGuest");
                advance(10);
            }
            case 5 -> {
                check(snapshot.online().stream().noneMatch(row -> row.name().equals("HuntGuest") && row.selected()),
                        "participant can be deselected");
                click(menu(client), "HuntGuest");
                advance(10);
            }
            case 6 -> {
                check(snapshot.online().stream().allMatch(GameSnapshot.OnlineRow::selected), "both players selected");
                check(snapshot.pvp(), "PvP enabled by default and guest cannot toggle it");
                click(menu(client), "PvP:");
                advance(10);
            }
            case 7 -> {
                check(!snapshot.pvp(), "organizer toggled PvP in the GUI");
                click(menu(client), "Компас");
                advance(10);
            }
            case 8 -> {
                check(snapshot.compass(), "organizer enabled tracking in the GUI");
                click(menu(client), "Начать раунд");
                advance(10);
            }
            case 9 -> {
                check(snapshot.phase().equals("IDLE"), "GUI first click only requests confirmation");
                capture(client, "02-podtverzhdenie.png");
                click(menu(client), "Очистить и начать");
                advance(8);
            }
            case 10 -> {
                if (!snapshot.phase().equals("COUNTDOWN")) return;
                check(snapshot.goals().isEmpty() && snapshot.countdown() == 5, "countdown starts at 5 without revealing goals");
                hostX = client.player.getX();
                hostZ = client.player.getZ();
                check(onServer(server, () -> {
                    ServerPlayerEntity p = player(server, "HuntHost");
                    ServerPlayerEntity guest = player(server, "HuntGuest");
                    check(p.squaredDistanceTo(guest) >= 1.0 && p.squaredDistanceTo(guest) < 65,
                            "players spawn around their common start without overlap");
                    var world = p.getServerWorld();
                    var floor = p.getBlockPos().down();
                    var hit = new BlockHitResult(Vec3d.ofCenter(floor), Direction.UP, floor, false);
                    check(AttackEntityCallback.EVENT.invoker().interact(p, world, Hand.MAIN_HAND, guest, null) == ActionResult.FAIL,
                            "countdown blocks attacks");
                    check(AttackBlockCallback.EVENT.invoker().interact(p, world, Hand.MAIN_HAND, floor, Direction.UP) == ActionResult.FAIL
                            && !PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(world, p, floor, world.getBlockState(floor), null)
                            && UseBlockCallback.EVENT.invoker().interact(p, world, Hand.MAIN_HAND, hit) == ActionResult.FAIL,
                            "countdown blocks break and placement interaction handlers");
                    return !p.getInventory().contains(new ItemStack(Items.APPLE))
                            && p.getHealth() == p.getMaxHealth() && p.getHungerManager().getFoodLevel() == 20
                            && !server.getGameRules().getBoolean(GameRules.KEEP_INVENTORY)
                            && BlockHuntMod.game(server).blocksInteraction(p);
                }), "confirmed start clears inventory and prepares survival/countdown");
                capture(client, "03-otschet.png");
                client.options.forwardKey.setPressed(true);
                advance(22);
            }
            case 11 -> {
                client.options.forwardKey.setPressed(false);
                check(Math.hypot(client.player.getX() - hostX, client.player.getZ() - hostZ) < 0.5,
                        "client cannot walk away during countdown");
                advance(1);
            }
            case 12 -> {
                if (!snapshot.phase().equals("ACTIVE")) return;
                if (!onServer(server, () -> {
                    var tracker = player(server, "HuntHost").getInventory().getStack(0).get(DataComponentTypes.LODESTONE_TRACKER);
                    return tracker != null && tracker.target().isPresent();
                })) return;
                firstGoals = snapshot.goals();
                Files.write(FIRST_GOALS_FILE, firstGoals);
                capture(client, "10-start.png");
                check(firstGoals.size() == 3 && new HashSet<>(firstGoals).size() == 3, "three unique goals");
                check(snapshot.ownGoals().stream().noneMatch(Boolean::booleanValue), "tracker compass gives no progress");
                check(onServer(server, () -> {
                    ServerPlayerEntity p = player(server, "HuntHost");
                    ServerPlayerEntity g = player(server, "HuntGuest");
                    var tracker = p.getInventory().getStack(0).get(DataComponentTypes.LODESTONE_TRACKER);
                    return tracker != null && tracker.target().isPresent()
                            && tracker.target().get().dimension().equals(g.getWorld().getRegistryKey());
                }), "tracker acquires a living opponent in the same dimension");
                onServer(server, () -> {
                    var h = player(server, "HuntHost");
                    var g = player(server, "HuntGuest");
                    check(!g.damage(g.getDamageSources().playerAttack(h), 2), "PvP off blocks player damage");
                    give(h, firstGoals.get(0));
                    return null;
                });
                advance(60);
            }
            case 13 -> {
                check(snapshot.ownGoals().getFirst() && row(snapshot, "HuntHost").progress() == 1,
                        "the HUD updates on acquisition");
                check(discoveryMessages.equals(List.of(russianDiscovery("HuntHost", firstGoals.getFirst()))),
                        "Russian chat announces the localized item once while held");
                capture(client, "04-hud-scale-2.png");
                client.options.getGuiScale().setValue(3);
                advance(12);
            }
            case 14 -> {
                if (!Files.exists(LATE_FILE)) return;
                if (FabricLoader.getInstance().isModLoaded("random_all") && !testRandomAll(client, server, snapshot)) return;
                check(client.getWindow().getScaleFactor() == 3, "HUD checked at GUI scale 3");
                capture(client, "05-hud-scale-3.png");
                onServer(server, () -> {
                    var h = player(server, "HuntHost");
                    var g = player(server, "HuntGuest");
                    Item target = item(firstGoals.getFirst());
                    for (int i = 0; i < h.getInventory().size(); i++) {
                        if (!h.getInventory().getStack(i).isOf(target)
                                || h.getInventory().getStack(i).contains(DataComponentTypes.CUSTOM_DATA)) continue;
                        ItemStack stack = h.getInventory().removeStack(i);
                        ItemEntity dropped = h.dropItem(stack, false, true);
                        check(dropped != null, "target dropped into the world");
                        dropped.setPickupDelay(0);
                        dropped.onPlayerCollision(g);
                        break;
                    }
                    return null;
                });
                advance(12);
            }
            case 15 -> {
                check(row(snapshot, "HuntHost").progress() == 0 && row(snapshot, "HuntGuest").progress() == 1,
                        "target transfer removes and adds progress");
                check(discoveryMessages.equals(List.of(russianDiscovery("HuntHost", firstGoals.getFirst()),
                                russianDiscovery("HuntGuest", firstGoals.getFirst()))),
                        "Russian chat announces the new holder after transfer");
                onServer(server, () -> {
                    var g = player(server, "HuntGuest");
                    boolean kicked = g.networkHandler != null;
                    check(kicked, "guest connection present before reconnect test");
                    g.networkHandler.disconnect(Text.literal("Block Hunt QA reconnect"));
                    return null;
                });
                advance(0);
            }
            case 16 -> {
                if (row(snapshot, "HuntGuest").connected()) return;
                check(row(snapshot, "HuntGuest").progress() == 1, "offline progress and participant name retained");
                advance(0);
            }
            case 17 -> {
                if (!row(snapshot, "HuntGuest").connected()) return;
                check(row(snapshot, "HuntGuest").progress() == 1, "progress resumes after LAN reconnect");
                onServer(server, () -> {
                    var g = player(server, "HuntGuest");
                    g.teleport(server.getWorld(World.NETHER), 0, 100, 0, 0, 0);
                    return null;
                });
                advance(26);
            }
            case 18 -> {
                if (!onServer(server, () -> {
                    var h = player(server, "HuntHost");
                    return h.getInventory().getStack(0).get(DataComponentTypes.LODESTONE_TRACKER).target().isEmpty();
                })) return;
                check(row(snapshot, "HuntGuest").progress() == 1, "progress survives dimension change");
                onServer(server, () -> {
                    var g = player(server, "HuntGuest");
                    var h = player(server, "HuntHost");
                    check(g.getWorld().getRegistryKey().equals(World.NETHER), "guest reached the Nether");
                    check(h.getInventory().getStack(0).get(DataComponentTypes.LODESTONE_TRACKER).target().isEmpty(),
                            "tracker clears when both players are in different dimensions");
                    g.teleport(h.getServerWorld(), h.getX() + 3, h.getY(), h.getZ(), 0, 0);
                    BlockHuntMod.game(server).setPvp(true);
                    return null;
                });
                advance(85);
            }
            case 19 -> {
                onServer(server, () -> {
                    var g = player(server, "HuntGuest");
                    var h = player(server, "HuntHost");
                    check(g.damage(g.getDamageSources().playerAttack(h), 40), "PvP on allows lethal player damage");
                    check(!g.isAlive(), "guest died");
                    Item goal = item(firstGoals.getFirst());
                    check(!g.getServerWorld().getEntitiesByClass(ItemEntity.class, new Box(g.getBlockPos()).expand(8),
                            dropped -> dropped.getStack().isOf(goal)
                                    && !dropped.getStack().contains(DataComponentTypes.CUSTOM_DATA)).isEmpty(),
                            "real target dropped on death despite world's original keepInventory");
                    return null;
                });
                advance(18);
            }
            case 20 -> {
                if (!onServer(server, () -> player(server, "HuntGuest").isAlive())) return;
                check(row(snapshot, "HuntGuest").progress() == 0, "death lowers progress and respawn retains membership");
                healthBeforeWin = onServer(server, () -> {
                    var host = player(server, "HuntHost");
                    for (String id : firstGoals) give(host, id);
                    return host.getHealth();
                });
                advance(10);
            }
            case 21 -> {
                check(snapshot.phase().equals("FINISHED"), "round ended automatically");
                check(row(snapshot, "HuntHost").wins() == 1 && row(snapshot, "HuntGuest").wins() == 0,
                        "only the sole winner received one point");
                check(onServer(server, () -> server.getGameRules().getBoolean(GameRules.KEEP_INVENTORY)),
                        "keepInventory restored after victory");
                check(onServer(server, () -> player(server, "HuntHost").getHealth()) >= healthBeforeWin,
                        "decorative fireworks do not damage the winner");
                capture(client, "06-pobeda.png");
                finishTime = snapshot.elapsedTicks();
                advance(24);
            }
            case 22 -> {
                check(snapshot.elapsedTicks() == finishTime && row(snapshot, "HuntHost").wins() == 1,
                        "timer stopped and winner was not awarded twice");
                command(client, "blockhunt restart");
                command(client, "blockhunt restart confirm");
                advance(0);
            }
            case 23 -> {
                if (!snapshot.phase().equals("ACTIVE")) return;
                check(!new HashSet<>(snapshot.goals()).equals(new HashSet<>(firstGoals)), "rematch has a different goal set");
                check(snapshot.ownGoals().stream().noneMatch(Boolean::booleanValue), "tracking compass is excluded from goals on rematch");
                List<String> goals = snapshot.goals();
                onServer(server, () -> {
                    for (String name : List.of("HuntHost", "HuntGuest")) {
                        for (String id : goals) give(player(server, name), id);
                    }
                    return null;
                });
                advance(12);
            }
            case 24 -> {
                check(snapshot.phase().equals("FINISHED"), "same-tick tie finishes the round");
                check(row(snapshot, "HuntHost").wins() == 2 && row(snapshot, "HuntGuest").wins() == 1,
                        "both same-tick winners receive one point");
                capture(client, "07-sovmestnaya-pobeda.png");
                advance(10);
            }
            case 25 -> {
                command(client, "blockhunt start");
                command(client, "blockhunt start confirm");
                advance(10);
            }
            case 26 -> {
                check(snapshot.phase().equals("COUNTDOWN"), "a third round can start after a tie");
                command(client, "blockhunt stop");
                advance(10);
            }
            case 27 -> {
                check(snapshot.phase().equals("IDLE") && snapshot.goals().isEmpty(), "stop clears synchronized round state");
                check(onServer(server, () -> server.getGameRules().getBoolean(GameRules.KEEP_INVENTORY)),
                        "keepInventory restored after manual stop");
                var reloaded = onServer(server, () -> life.four.blockhunt.WorldData.load(server));
                check(reloaded.wins.size() == 2 && reloaded.wins.values().stream().mapToInt(Integer::intValue).sum() == 3,
                        "win statistics saved to the test world's data file");
                check(Files.exists(Path.of("..", "qa-guest", "guest-passed")), "guest verified its own state");
                check(Files.exists(LATE_FILE), "a late client joined without being entered into the running round");
                capture(client, "08-posle-ostanovki.png");
                advance(12);
            }
            case 28 -> {
                Files.writeString(DONE_FILE, "PASS\n");
                LOG.info("BLOCK HUNT QA HOST PASSED: two-client LAN, GUI, progress, reconnect, dimensions, PvP, death, wins, tie, rematch, stop.");
                advance(20);
            }
            case 29 -> { finished = true; client.scheduleStop(); }
            default -> throw new AssertionError("unexpected step");
        }
    }

    private boolean testRandomAll(MinecraftClient client, IntegratedServer server, GameSnapshot snapshot) throws Exception {
        if (randomAllPosition == null) {
            randomAllTick = snapshot.elapsedTicks();
            onServer(server, () -> {
                var host = player(server, "HuntHost");
                var world = host.getServerWorld();
                randomAllPosition = host.getBlockPos().add(0, 1, -5);
                Box bounds = new Box(randomAllPosition).expand(7);
                existingDrops = world.getEntitiesByClass(ItemEntity.class, bounds, entity -> true).stream()
                        .map(ItemEntity::getUuid).collect(Collectors.toSet());
                var testBlock = Registries.BLOCK.get(Identifier.of("random_all", "random_all"));
                check(world.setBlockState(randomAllPosition, testBlock.getDefaultState())
                        && host.interactionManager.tryBreakBlock(randomAllPosition), "Random All block breaks during an active hunt");
                return null;
            });
            return false;
        }
        if (!randomAllCaptured && snapshot.elapsedTicks() - randomAllTick >= 15) {
            capture(client, "11-random-all-i-block-hunt.png");
            randomAllCaptured = true;
        }
        if (snapshot.elapsedTicks() - randomAllTick < 58) return false;
        check(onServer(server, () -> {
            var world = player(server, "HuntHost").getServerWorld();
            return !world.getEntitiesByClass(ItemEntity.class, new Box(randomAllPosition).expand(7),
                    entity -> !existingDrops.contains(entity.getUuid())).isEmpty();
        }), "Random All roulette dropped a reward while Block Hunt was running");
        check(row(snapshot, "HuntHost").progress() == 1, "Random All loot in the world does not count until acquired");
        Files.writeString(RANDOM_ALL_FILE, "PASS\n");
        return true;
    }

    private void guest(MinecraftClient client) throws Exception {
        if (Files.exists(DONE_FILE) && guestTieReported) {
            finished = true;
            client.scheduleStop();
            return;
        }
        if (client.currentScreen instanceof TitleScreen && client.getOverlay() == null && guestConnects == 0) {
            Files.deleteIfExists(Path.of("guest-passed"));
            if (!Files.exists(PORT_FILE)) return;
            client.options.getGuiScale().setValue(2);
            client.options.getMaxFps().setValue(30);
            client.options.getViewDistance().setValue(6);
            client.getTutorialManager().setStep(TutorialStep.NONE);
            connect(client);
            return;
        }
        if (client.currentScreen instanceof DisconnectedScreen && guestConnects == 1 && guestReported) {
            if (++stage < 25) return;
            connect(client);
            return;
        }
        if (client.player == null || BlockHuntClient.state() == null) return;
        GameSnapshot snapshot = BlockHuntClient.state();
        if (!guestSent) {
            check(!snapshot.organizer(), "LAN guest has no organizer permissions");
            guestSent = true;
            command(client, "blockhunt");
            BlockHuntClient.send("pvp");
        } else if (!guestMenuHidden) {
            check(!(client.currentScreen instanceof OrganizerScreen), "guest is denied the organizer menu");
            guestMenuHidden = true;
        }
        if (snapshot.phase().equals("ACTIVE") && !guestReported && Files.exists(FIRST_GOALS_FILE)) {
            check(snapshot.goals().equals(Files.readAllLines(FIRST_GOALS_FILE)), "guest received the same three goals in the same order");
            guestReported = true;
        }
        if (snapshot.phase().equals("ACTIVE") && !guestCaptured
                && row(snapshot, "HuntHost").progress() == 1) {
            check(client.getLanguageManager().getLanguage().equals("en_us"), "guest uses English");
            firstGoals = snapshot.goals();
            check(discoveryMessages.equals(List.of(englishDiscovery("HuntHost", firstGoals.getFirst()))),
                    "English chat announces the same item with its English name");
            capture(client, "09-guest-hud-en.png");
            guestCaptured = true;
        }
        if (snapshot.phase().equals("ACTIVE") && guestConnects == 1 && guestCaptured && !guestReadTransferAnnouncement
                && row(snapshot, "HuntGuest").progress() == 1) {
            check(discoveryMessages.equals(List.of(englishDiscovery("HuntHost", firstGoals.getFirst()),
                            englishDiscovery("HuntGuest", firstGoals.getFirst()))),
                    "English chat announces the transfer exactly once");
            guestReadTransferAnnouncement = true;
        }
        if (!guestRespawned && client.player.isDead()) {
            client.player.requestRespawn();
            guestRespawned = true;
        }
        if (snapshot.phase().equals("FINISHED") && row(snapshot, "HuntGuest").wins() == 1 && !guestTieReported) {
            check(guestConnects == 2 && guestRespawned && guestCaptured, "guest reconnected, respawned and rendered the HUD");
            check(guestReadTransferAnnouncement, "guest verified both localized discovery messages");
            check(row(snapshot, "HuntHost").wins() == 2 && snapshot.ownGoals().stream().allMatch(Boolean::booleanValue),
                    "guest received synchronized tie results");
            guestTieReported = true;
            Files.writeString(Path.of("guest-passed"), "PASS\n");
            LOG.info("BLOCK HUNT QA GUEST PASSED");
        }
    }

    private void late(MinecraftClient client) throws Exception {
        if (client.currentScreen instanceof TitleScreen && client.getOverlay() == null && guestConnects == 0) {
            if (!Files.exists(FIRST_GOALS_FILE) || !Files.exists(PORT_FILE)) return;
            client.options.getViewDistance().setValue(4);
            client.options.getMaxFps().setValue(20);
            client.getTutorialManager().setStep(TutorialStep.NONE);
            connect(client);
            return;
        }
        GameSnapshot snapshot = BlockHuntClient.state();
        if (client.player == null || snapshot == null || !snapshot.phase().equals("ACTIVE")) return;
        check(snapshot.players().size() == 2 && snapshot.players().stream().noneMatch(row -> row.name().equals("HuntLate"))
                && snapshot.goals().isEmpty(), "late join is outside the round and receives no private target state");
        Files.writeString(LATE_FILE, "PASS\n");
        LOG.info("BLOCK HUNT QA LATE JOIN PASSED");
        finished = true;
        client.scheduleStop();
    }

    private void connect(MinecraftClient client) throws Exception {
        String address = "127.0.0.1:" + Files.readString(PORT_FILE).trim();
        ConnectScreen.connect(new TitleScreen(), client, ServerAddress.parse(address),
                new ServerInfo("Block Hunt QA", address, ServerInfo.ServerType.LAN), false, null);
        guestConnects++;
    }

    private static void configurePools(Path root) throws Exception {
        Path config = root.resolve("config/blockhunt/item_pools.json");
        Files.createDirectories(config.getParent());
        Files.writeString(config, """
                {"pools":{
                  "EASY":["dirt","sand","glass","torch"],
                  "NORMAL":["compass","iron_ingot","bucket","bookshelf"],
                  "HARD":["diamond","obsidian","golden_apple","ender_pearl"],
                  "EXTREME":["netherite_ingot","nether_star","elytra","dragon_egg"]
                }}
                """);
    }

    private static OrganizerScreen menu(MinecraftClient client) {
        check(client.currentScreen instanceof OrganizerScreen, "organizer menu is open");
        return (OrganizerScreen) client.currentScreen;
    }

    private static void click(OrganizerScreen screen, String caption) {
        ButtonWidget button = screen.children().stream().filter(ButtonWidget.class::isInstance)
                .map(ButtonWidget.class::cast).filter(b -> b.getMessage().getString().contains(caption))
                .findFirst().orElseThrow(() -> new AssertionError("button missing: " + caption));
        check(button.mouseClicked(button.getX() + 2, button.getY() + 2, 0), "click " + caption);
    }

    private static void command(MinecraftClient client, String command) {
        client.player.networkHandler.sendChatCommand(command);
    }

    private static void capture(MinecraftClient client, String file) {
        ScreenshotRecorder.saveScreenshot(client.runDirectory, file, client.getFramebuffer(),
                text -> LOG.info("QA screenshot: {}", text.getString()));
    }

    private static <T> T onServer(IntegratedServer server, Callable<T> work) {
        return server.submit(() -> {
            try { return work.call(); }
            catch (Exception e) { throw new IllegalStateException(e); }
        }).join();
    }

    private static ServerPlayerEntity player(IntegratedServer server, String name) {
        return Objects.requireNonNull(server.getPlayerManager().getPlayer(name), name);
    }

    private static Item item(String id) { return Registries.ITEM.get(Identifier.of(id)); }

    private static String russianDiscovery(String player, String id) {
        return player + " нашёл предмет «" + item(id).getDefaultStack().getName().getString() + "»";
    }

    private static String englishDiscovery(String player, String id) {
        return player + " found the item “" + item(id).getDefaultStack().getName().getString() + "”";
    }

    private static void give(ServerPlayerEntity player, String id) {
        check(player.getInventory().insertStack(new ItemStack(item(id))), "give fixture item " + id);
    }

    private static GameSnapshot.PlayerRow row(GameSnapshot snapshot, String name) {
        return snapshot.players().stream().filter(r -> r.name().equals(name)).findFirst().orElseThrow();
    }

    private void advance(int delay) { stage++; wait = delay; }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        LOG.info("QA PASS: {}", message);
    }
}
