package com.fourthrunestudio.ravenmap;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class GuildScreen extends Screen {
    private final RavenScreen parent;
    private RavenPackets.View listing;
    private String status = "";
    private int page;
    private boolean pending;
    private int timeout;
    private int left;
    private int top;
    private EditBox name;

    GuildScreen(RavenScreen parent) {
        super(tr("guilds"));
        this.parent = parent;
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("ravenmap." + key, args);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        left = (width - 300) / 2;
        top = (height - 216) / 2;
        rebuild();
        refresh();
    }

    void refresh() {
        request(RavenPackets.DIRECTORY, "");
    }

    private void request(int action, String argument) {
        RavenClient.request(new RavenPackets.Request(action, parent.viewedDimension(), page, 0, 0, argument));
    }

    private void act(int action, String argument) {
        pending = true;
        timeout = 0;
        request(action, argument);
        rebuild();
    }

    @Override public void tick() {
        if (pending && ++timeout >= 100) {
            pending = false;
            status = "ravenmap.status.timeout";
            rebuild();
        }
    }

    void response(String key) {
        var incoming = RavenClient.view;
        if (incoming.pages() == 0) return;
        if (pending && key.isEmpty()) return;
        pending = false;
        if (!key.isEmpty()) status = key;
        boolean changed = listing == null || !listing.directory().equals(incoming.directory())
            || !java.util.Objects.equals(listing.guild(), incoming.guild()) || listing.page() != incoming.page()
            || listing.pages() != incoming.pages() || !key.isEmpty();
        listing = incoming;
        page = incoming.page();
        if (changed) rebuild();
    }

    private Button button(int x, int y, int width, Component label, Runnable press, boolean active) {
        var widget = addRenderableWidget(AstralWidgets.button(font, left + x, top + y, width, label, press));
        widget.active = active;
        return widget;
    }

    private void rebuild() {
        String draft = name == null ? "" : name.getValue();
        clearWidgets();
        name = new EditBox(font, left + 22, top + 176, 108, 18, tr("guild_name"));
        name.setMaxLength(24);
        name.setHint(tr("guild_name"));
        name.setValue(draft);
        addRenderableWidget(name);
        boolean member = listing != null && listing.guild() != null;
        name.setEditable(!member && !pending);
        button(134, 176, 71, tr("guild_create"), () -> act(RavenPackets.CREATE_GUILD, name.getValue()), !member && !pending);
        button(208, 176, 72, tr("guild_leave"), () -> act(RavenPackets.LEAVE_GUILD, ""), member && !pending);
        button(22, 152, 22, Component.literal("<"), () -> { page--; refresh(); }, listing != null && listing.page() > 0);
        button(47, 152, 22, Component.literal(">"), () -> { page++; refresh(); }, listing != null && listing.page() + 1 < listing.pages());
        button(227, 152, 53, tr("guild_back"), this::onClose, true);
        if (listing == null) return;
        for (int i = 0; i < listing.directory().size(); i++) {
            var guild = listing.directory().get(i);
            int y = 35 + i * 19;
            button(171, y, 57, tr("guild_map"), () -> {
                parent.focus(guild.first());
                onClose();
            }, guild.first() != null);
            button(232, y, 48, tr("guild_join"), () -> act(RavenPackets.JOIN_GUILD, guild.id()), !member && !pending);
        }
    }

    @Override public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        extractTransparentBackground(graphics);
        AstralWidgets.frame(graphics, left, top, left + 300, top + 216, left + 255);
        graphics.centeredText(font, getTitle(), width / 2, top + 25, RavenClient.GOLD);
        if (listing != null) {
            if (listing.directory().isEmpty()) graphics.text(font, tr("guild_empty"), left + 22, top + 42, RavenClient.INK);
            for (int i = 0; i < listing.directory().size(); i++) {
                var guild = listing.directory().get(i);
                int y = top + 35 + i * 19;
                graphics.fill(left + 20, y, left + 167, y + 18, 0xff15242d);
                graphics.text(font, font.plainSubstrByWidth(guild.name(), 95), left + 23, y + 5, RavenClient.INK);
                graphics.text(font, guild.members() + " / " + guild.claims(), left + 122, y + 5, RavenClient.GOLD);
            }
            graphics.text(font, tr("guild_page", listing.page() + 1, listing.pages()), left + 76, top + 157, RavenClient.INK);
        }
        Component footer = !status.isEmpty() ? Component.translatable(status)
            : listing != null && listing.guildName() != null ? tr("guild_current", listing.guildName()) : tr("guild_legend");
        graphics.fill(left + 23, top + 200, left + 232, top + 211, 0xee111721);
        graphics.text(font, font.plainSubstrByWidth(footer.getString(), 204), left + 26, top + 201, RavenClient.GOLD);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }
}
