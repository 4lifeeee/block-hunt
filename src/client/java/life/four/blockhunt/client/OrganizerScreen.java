package life.four.blockhunt.client;

import life.four.blockhunt.GameSnapshot;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

public final class OrganizerScreen extends Screen {
    private GameSnapshot state;
    private String armed;
    private int page;
    private int warningY;

    public OrganizerScreen(GameSnapshot state) {
        super(Text.translatable("blockhunt.menu.title"));
        this.state = state;
    }

    @Override
    protected void init() {
        int center = width / 2;
        int y = 48;
        int playerWidth = Math.min(180, (width - 22) / 2);
        int left = center - playerWidth - 5;
        int right = center + 5;
        int rows = Math.max(1, (height - 186) / 22);
        int pageSize = rows * 2;
        int pages = Math.max(1, (state.online().size() + pageSize - 1) / pageSize);
        page = Math.min(page, pages - 1);
        int start = page * pageSize;
        int end = Math.min(state.online().size(), start + pageSize);
        for (int i = start; i < end; i++) {
            GameSnapshot.OnlineRow row = state.online().get(i);
            int column = (i - start) % 2;
            int line = (i - start) / 2;
            Text label = Text.literal((row.selected() ? "✓ " : "○ ") + row.name() + "  ★" + row.wins())
                    .formatted(row.selected() ? Formatting.GREEN : Formatting.GRAY);
            addDrawableChild(ButtonWidget.builder(label, button -> {
                BlockHuntClient.send("player:" + row.uuid());
                button.active = false;
            }).dimensions(column == 0 ? left : right, y + line * 22, playerWidth, 20).build()).active = idle();
        }
        y += ((end - start + 1) / 2) * 22 + 8;
        if (pages > 1) {
            addDrawableChild(ButtonWidget.builder(Text.literal("◀"), button -> { page--; rebuild(); })
                    .dimensions(center - 60, y, 20, 20).build()).active = page > 0;
            addDrawableChild(ButtonWidget.builder(Text.literal("▶"), button -> { page++; rebuild(); })
                    .dimensions(center + 40, y, 20, 20).build()).active = page + 1 < pages;
            y += 24;
        }
        addDrawableChild(ButtonWidget.builder(Text.translatable("blockhunt.menu.difficulty",
                Text.translatable("blockhunt.difficulty." + state.difficulty().toLowerCase(java.util.Locale.ROOT))),
                button -> BlockHuntClient.send("difficulty")).dimensions(left, y, playerWidth, 20).build()).active = idle();
        addDrawableChild(ButtonWidget.builder(toggle("blockhunt.menu.pvp", state.pvp()),
                button -> BlockHuntClient.send("pvp")).dimensions(right, y, playerWidth, 20).build());
        y += 24;
        addDrawableChild(ButtonWidget.builder(toggle("blockhunt.menu.compass", state.compass()),
                button -> BlockHuntClient.send("compass")).dimensions(left, y, playerWidth, 20).build()).active = idle();
        addDrawableChild(ButtonWidget.builder(Text.translatable("blockhunt.menu.reset"),
                button -> BlockHuntClient.send("resetstats")).dimensions(right, y, playerWidth, 20).build());
        y += 26;
        if (armed == null) {
            addDrawableChild(roundButton("start", left, y, playerWidth)).active = idle();
            addDrawableChild(roundButton("rematch", right, y, playerWidth)).active = !state.phase().equals("IDLE");
            addDrawableChild(ButtonWidget.builder(Text.translatable("blockhunt.menu.stop"),
                    button -> BlockHuntClient.send("stop")).dimensions(left, y + 24, playerWidth, 20).build())
                    .active = !state.phase().equals("IDLE");
        } else {
            addDrawableChild(ButtonWidget.builder(Text.translatable("blockhunt.menu.confirm").formatted(Formatting.RED), button -> {
                BlockHuntClient.send("confirm:" + armed);
                armed = null;
                rebuild();
                close();
            }).dimensions(left, y, playerWidth, 20).build());
            addDrawableChild(ButtonWidget.builder(Text.translatable("gui.cancel"), button -> {
                BlockHuntClient.send("cancel");
                armed = null;
                rebuild();
            }).dimensions(right, y, playerWidth, 20).build());
            warningY = y + 25;
        }
    }

    private ButtonWidget roundButton(String action, int x, int y, int width) {
        return ButtonWidget.builder(Text.translatable("blockhunt.menu." + action), button -> {
            BlockHuntClient.send("prepare:" + action);
            armed = action;
            rebuild();
        }).dimensions(x, y, width, 20).build();
    }

    private boolean idle() { return state.phase().equals("IDLE") || state.phase().equals("FINISHED"); }

    private Text toggle(String key, boolean value) {
        return Text.translatable(key, Text.translatable(value ? "blockhunt.on" : "blockhunt.off"));
    }

    private void rebuild() {
        clearChildren();
        init();
    }

    public void refresh(GameSnapshot next) {
        boolean changed = !this.state.phase().equals(next.phase()) || !this.state.online().equals(next.online())
                || !this.state.difficulty().equals(next.difficulty()) || this.state.pvp() != next.pvp()
                || this.state.compass() != next.compass();
        this.state = next;
        if (changed) {
            armed = null;
            rebuild();
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 18, 0xFFD56A);
        context.drawCenteredTextWithShadow(textRenderer, Text.translatable("blockhunt.menu.roster"), width / 2, 34, 0xFFFFFF);
        if (armed != null) {
            var lines = textRenderer.wrapLines(Text.translatable("blockhunt.confirm.warning"), width - 22);
            for (int i = 0; i < lines.size(); i++) {
                var line = lines.get(i);
                context.drawTextWithShadow(textRenderer, line, (width - textRenderer.getWidth(line)) / 2,
                        warningY + i * 10, 0xFFB59B);
            }
        }
    }

    @Override public boolean shouldPause() { return false; }
}
