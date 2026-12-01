package life.four.blockhunt.client;

import com.google.gson.Gson;
import life.four.blockhunt.BlockHuntNetworking;
import life.four.blockhunt.GameSnapshot;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.text.OrderedText;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class BlockHuntClient implements ClientModInitializer {
    private static final Gson GSON = new Gson();
    private static GameSnapshot state;
    private static final boolean[] previousGoals = new boolean[3];
    private static final int[] pulse = new int[3];

    public static GameSnapshot state() { return state; }

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(BlockHuntNetworking.StatePayload.ID, (payload, context) ->
                context.client().execute(() -> acceptState(GSON.fromJson(payload.json(), GameSnapshot.class))));
        ClientPlayNetworking.registerGlobalReceiver(BlockHuntNetworking.OpenMenuPayload.ID, (payload, context) ->
                context.client().execute(() -> {
                    GameSnapshot next = GSON.fromJson(payload.json(), GameSnapshot.class);
                    state = next;
                    context.client().setScreen(new OrganizerScreen(next));
                }));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            for (int i = 0; i < pulse.length; i++) if (pulse[i] > 0) pulse[i]--;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            state = null;
            Arrays.fill(previousGoals, false);
            Arrays.fill(pulse, 0);
        });
        HudRenderCallback.EVENT.register((context, tickCounter) -> renderHud(context));
    }

    private static void acceptState(GameSnapshot next) {
        List<Boolean> nextGoals = next.ownGoals() == null ? List.of() : next.ownGoals();
        for (int i = 0; i < 3; i++) {
            boolean now = i < nextGoals.size() && nextGoals.get(i);
            if (now && !previousGoals[i]) pulse[i] = 16;
            previousGoals[i] = now;
        }
        state = next;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.currentScreen instanceof OrganizerScreen screen) screen.refresh(next);
    }

    private static void renderHud(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (state == null || client.player == null || client.options.hudHidden || !state.phase().equals("ACTIVE")) return;
        boolean participant = state.players().stream().anyMatch(row -> row.uuid().equals(client.player.getUuidAsString()));
        if (!participant) return;
        int width = client.getWindow().getScaledWidth();
        int center = width / 2;
        int panelWidth = Math.min(300, width - 12);
        int left = center - panelWidth / 2;
        context.fill(left, 5, left + panelWidth, 79, 0xD0101010);
        context.drawBorder(left, 5, panelWidth, 74, 0xFFB58A35);
        Text title = Text.translatable("blockhunt.title").formatted(Formatting.GOLD, Formatting.BOLD);
        context.drawCenteredTextWithShadow(client.textRenderer, title, center, 9, 0xFFFFFF);
        context.drawCenteredTextWithShadow(client.textRenderer, formatTime(state.elapsedTicks()), center, 20, 0xDDDDDD);

        List<ItemStack> stacks = new ArrayList<>();
        for (String id : state.goals()) {
            Item item = Registries.ITEM.get(Identifier.of(id));
            stacks.add(item.getDefaultStack());
        }
        int slotWidth = (panelWidth - 12) / 3;
        int slotsLeft = center - (slotWidth * 3) / 2;
        for (int i = 0; i < Math.min(3, stacks.size()); i++) {
            int x = slotsLeft + i * slotWidth;
            boolean owned = i < state.ownGoals().size() && state.ownGoals().get(i);
            int lift = owned ? Math.min(3, pulse[i] / 4) : 0;
            int slotCenter = x + slotWidth / 2;
            context.fill(x + 2, 33 - lift, x + slotWidth - 2, 74 - lift, owned ? 0xD0255E31 : 0xD0323232);
            context.drawBorder(x + 2, 33 - lift, slotWidth - 4, 41, owned ? 0xFF59D66F : 0xFF777777);
            context.drawItem(stacks.get(i), slotCenter - 8, 37 - lift);
            if (owned) context.drawTextWithShadow(client.textRenderer, "✓", x + slotWidth - 13, 37 - lift, 0x66FF77);
            List<OrderedText> lines = client.textRenderer.wrapLines(stacks.get(i).getName(), slotWidth - 12);
            int textY = (lines.size() == 1 ? 60 : 55) - lift;
            for (int line = 0; line < Math.min(2, lines.size()); line++) {
                OrderedText name = lines.get(line);
                context.drawTextWithShadow(client.textRenderer, name, slotCenter - client.textRenderer.getWidth(name) / 2,
                        textY + line * 9, owned ? 0xB8FFBF : 0xF0F0F0);
            }
        }

        int tableTop = 87;
        int maxRows = Math.max(0, (client.getWindow().getScaledHeight() - tableTop - 63) / 13);
        int rows = Math.min(maxRows, state.players().size());
        if (rows > 0) {
            int tableWidth = 142;
            int right = width - 6;
            int tableLeft = Math.max(4, right - tableWidth);
            int tableHeight = 18 + rows * 13;
            context.fill(tableLeft, tableTop, right, tableTop + tableHeight, 0xD0101010);
            context.drawBorder(tableLeft, tableTop, right - tableLeft, tableHeight, 0xFF6D6D6D);
            Text heading = Text.translatable("blockhunt.menu.participants");
            if (rows < state.players().size()) heading = heading.copy().append(" +" + (state.players().size() - rows));
            context.drawCenteredTextWithShadow(client.textRenderer, heading,
                    (tableLeft + right) / 2, tableTop + 5, 0xFFD77A);
            for (int i = 0; i < rows; i++) {
                GameSnapshot.PlayerRow row = state.players().get(i);
                int y = tableTop + 18 + i * 13;
                int color = row.connected() ? 0xFFFFFF : 0x888888;
                String name = client.textRenderer.trimToWidth(row.name(), tableWidth - 58);
                context.drawTextWithShadow(client.textRenderer, name, tableLeft + 5, y, color);
                context.drawTextWithShadow(client.textRenderer, row.progress() + "/3", right - 48, y,
                        row.progress() == 3 ? 0x66FF77 : 0xDDDDDD);
                context.drawTextWithShadow(client.textRenderer, "★" + row.wins(), right - 25, y, 0xFFD75A);
            }
        }
    }

    public static void send(String action) {
        ClientPlayNetworking.send(new BlockHuntNetworking.ActionPayload(action));
    }

    private static String formatTime(long ticks) {
        long seconds = ticks / 20;
        return "%02d:%02d".formatted(seconds / 60, seconds % 60);
    }
}
