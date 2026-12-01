package life.four.blockhunt;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.S2CPlayChannelEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.command.CommandSource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.TypedActionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Locale;
import java.util.WeakHashMap;

public final class BlockHuntMod implements ModInitializer {
    public static final String MOD_ID = "blockhunt";
    public static final Logger LOGGER = LoggerFactory.getLogger("Block Hunt");
    private static final Map<MinecraftServer, BlockHuntGame> GAMES = new WeakHashMap<>();

    public static BlockHuntGame game(MinecraftServer server) { return GAMES.get(server); }

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playS2C().register(BlockHuntNetworking.StatePayload.ID, BlockHuntNetworking.StatePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BlockHuntNetworking.OpenMenuPayload.ID, BlockHuntNetworking.OpenMenuPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(BlockHuntNetworking.ActionPayload.ID, BlockHuntNetworking.ActionPayload.CODEC);

        ServerLifecycleEvents.SERVER_STARTED.register(server -> GAMES.put(server, new BlockHuntGame(server)));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            BlockHuntGame game = GAMES.remove(server);
            if (game != null) game.shutdown();
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            BlockHuntGame game = game(server);
            if (game != null) game.tick();
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> game(server).onJoin(handler.player));
        S2CPlayChannelEvents.REGISTER.register((handler, sender, server, channels) -> {
            if (channels.contains(BlockHuntNetworking.StatePayload.ID.id())) {
                server.execute(() -> {
                    BlockHuntGame game = game(server);
                    if (game != null) game.refreshRoster();
                });
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            BlockHuntGame game = game(server);
            if (game != null) game.onDisconnect(handler.player);
        });
        ServerPlayNetworking.registerGlobalReceiver(BlockHuntNetworking.ActionPayload.ID, (payload, context) ->
                context.server().execute(() -> game(context.server()).handleAction(context.player(), payload.action())));

        registerProtectionEvents();
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
                CommandManager.literal("blockhunt")
                        .executes(context -> openMenu(context.getSource()))
                        .then(CommandManager.literal("start")
                                .requires(BlockHuntMod::canOrganize)
                                .executes(context -> request(context.getSource(), false))
                                .then(CommandManager.literal("confirm").executes(context -> confirm(context.getSource(), false))))
                        .then(CommandManager.literal("stop").requires(BlockHuntMod::canOrganize).executes(context -> stop(context.getSource())))
                        .then(CommandManager.literal("restart")
                                .requires(BlockHuntMod::canOrganize)
                                .executes(context -> request(context.getSource(), true))
                                .then(CommandManager.literal("confirm").executes(context -> confirm(context.getSource(), true))))
                        .then(CommandManager.literal("difficulty").requires(BlockHuntMod::canOrganize)
                                .then(CommandManager.argument("value", StringArgumentType.word())
                                        .suggests((context, builder) -> CommandSource.suggestMatching(
                                                new String[]{"easy", "normal", "hard", "extreme", "mixed"}, builder))
                                        .executes(context -> difficulty(context.getSource(), StringArgumentType.getString(context, "value")))))
                        .then(CommandManager.literal("pvp").requires(BlockHuntMod::canOrganize)
                                .then(CommandManager.literal("on").executes(context -> pvp(context.getSource(), true)))
                                .then(CommandManager.literal("off").executes(context -> pvp(context.getSource(), false))))
                        .then(CommandManager.literal("compass").requires(BlockHuntMod::canOrganize)
                                .then(CommandManager.literal("on").executes(context -> compass(context.getSource(), true)))
                                .then(CommandManager.literal("off").executes(context -> compass(context.getSource(), false))))
                        .then(CommandManager.literal("resetstats").requires(BlockHuntMod::canOrganize).executes(context -> reset(context.getSource())))
                        .then(CommandManager.literal("help").executes(context -> help(context.getSource())))
        ));
        LOGGER.info("Block Hunt 1.0.0 by 4life initialized");
    }

    private static void registerProtectionEvents() {
        AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) -> frozen(player) ? ActionResult.FAIL : ActionResult.PASS);
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (frozen(player)) return ActionResult.FAIL;
            if (player instanceof ServerPlayerEntity attacker && entity instanceof ServerPlayerEntity victim
                    && !game(player.getServer()).pvpAllowed(attacker, victim)) return ActionResult.FAIL;
            return ActionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> frozen(player) ? ActionResult.FAIL : ActionResult.PASS);
        UseItemCallback.EVENT.register((player, world, hand) -> frozen(player)
                ? TypedActionResult.fail(player.getStackInHand(hand)) : TypedActionResult.pass(player.getStackInHand(hand)));
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, entity) -> !frozen(player));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (!(entity instanceof ServerPlayerEntity victim)) return true;
            EntityAttacker attacker = EntityAttacker.from(source.getAttacker());
            if (attacker.player != null && (!game(victim.getServer()).pvpAllowed(attacker.player, victim)
                    || frozen(attacker.player))) return false;
            return !frozen(victim);
        });
    }

    private static boolean frozen(net.minecraft.entity.player.PlayerEntity player) {
        return player instanceof ServerPlayerEntity serverPlayer && game(serverPlayer.getServer()).blocksInteraction(serverPlayer);
    }

    private static boolean canOrganize(ServerCommandSource source) {
        return source.hasPermissionLevel(2)
                || (source.getPlayer() != null && source.getServer().isHost(source.getPlayer().getGameProfile()));
    }
    private static ServerPlayerEntity player(ServerCommandSource source) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) source.sendError(Text.translatable("blockhunt.error.ingame"));
        return player;
    }
    private static int openMenu(ServerCommandSource source) {
        ServerPlayerEntity player = player(source); if (player == null) return 0;
        game(source.getServer()).sendMenu(player); return 1;
    }
    private static int request(ServerCommandSource source, boolean restart) {
        ServerPlayerEntity player = player(source); if (player == null) return 0;
        game(source.getServer()).requestConfirmation(player, restart, false); return 1;
    }
    private static int confirm(ServerCommandSource source, boolean restart) {
        ServerPlayerEntity player = player(source); return player != null && game(source.getServer()).confirmCommand(player, restart) ? 1 : 0;
    }
    private static int stop(ServerCommandSource source) {
        game(source.getServer()).stop(Text.translatable("blockhunt.round.stopped")); return 1;
    }
    private static int difficulty(ServerCommandSource source, String value) {
        BlockHuntGame game = game(source.getServer());
        if (game.isRunning()) {
            source.sendError(Text.translatable("blockhunt.error.running"));
            return 0;
        }
        try {
            Difficulty choice = Difficulty.parse(value);
            game.setDifficulty(choice);
            source.sendFeedback(() -> Text.translatable("blockhunt.menu.difficulty",
                    Text.translatable("blockhunt.difficulty." + choice.name().toLowerCase(Locale.ROOT))), false);
            return 1;
        } catch (IllegalArgumentException e) {
            source.sendError(Text.translatable("blockhunt.error.difficulty"));
            return 0;
        }
    }
    private static int pvp(ServerCommandSource source, boolean value) { game(source.getServer()).setPvp(value); return 1; }
    private static int compass(ServerCommandSource source, boolean value) {
        BlockHuntGame game = game(source.getServer());
        if (game.isRunning()) {
            source.sendError(Text.translatable("blockhunt.error.running"));
            return 0;
        }
        game.setCompass(value);
        return 1;
    }
    private static int reset(ServerCommandSource source) { game(source.getServer()).resetStats(); return 1; }
    private static int help(ServerCommandSource source) {
        source.sendFeedback(() -> Text.translatable("blockhunt.help").append(
                "\n/blockhunt start|stop|restart\n/blockhunt difficulty easy|normal|hard|extreme|mixed\n"
                        + "/blockhunt pvp on|off\n/blockhunt compass on|off\n/blockhunt resetstats"), false);
        return 1;
    }

    private record EntityAttacker(ServerPlayerEntity player) {
        static EntityAttacker from(net.minecraft.entity.Entity entity) {
            if (entity instanceof ServerPlayerEntity player) return new EntityAttacker(player);
            if (entity instanceof net.minecraft.entity.projectile.ProjectileEntity projectile && projectile.getOwner() instanceof ServerPlayerEntity player) return new EntityAttacker(player);
            return new EntityAttacker(null);
        }
    }
}
