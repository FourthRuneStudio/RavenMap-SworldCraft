package com.fourthrunestudio.ravenmap;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;

final class RavenScreen extends Screen {
    private static final int MAP_X = 20;
    private static final int MAP_Y = 48;
    private static final int SIDE_WIDTH = 116;
    private int mapWidth;
    private int mapHeight;
    private int sideX;
    private static final int[] SCALES = {1, 2, 4, 8, 16, 32};
    private RavenClient.Raster raster;
    private final boolean atPlayer;

    private String dimension;
    private List<String> dimensions;
    private int left;
    private int top;
    private int centerX;
    private int centerZ;
    private int selectedX;
    private int selectedZ;
    private int scale = 0;
    private int confirmation;
    private boolean waiting;
    private boolean gridVisible;
    private boolean claimMode;
    private int strokeButton;
    private ChunkPos lastStrokeChunk;
    private final java.util.Set<Long> painted = new java.util.LinkedHashSet<>();
    private Button mode;
    private int waitingTicks;
    private int panButton;
    private boolean panned;
    private double dragX;
    private double dragZ;
    private String status = "";
    private EditBox waypointName;
    private Button buy;
    private Button release;
    private Button point;
    private Button nextPoint;
    private Button previous;
    private Button next;

    RavenScreen(boolean atPlayer) {
        super(Component.literal("RavenMap"));
        this.atPlayer = atPlayer;
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("ravenmap." + key, args);
    }

    @Override public boolean isPauseScreen() {
        return false;
    }

    @Override protected void init() {
        left = 5;
        top = 5;
        sideX = width - SIDE_WIDTH - 27;
        mapWidth = Math.max(1, sideX - MAP_X - 9);
        mapHeight = Math.max(1, height - MAP_Y - 31);
        if (raster != null) raster.close();
        raster = new RavenClient.Raster("atlas", mapWidth, mapHeight, false);
        boolean first = dimension == null;
        if (first) centerOnPlayer();
        dimensions = new java.util.ArrayList<>(RavenClient.atlas.dimensions(currentDimension()));
        if (!dimensions.contains(dimension)) dimensions.add(dimension);
        String draft = waypointName == null ? "" : waypointName.getValue();
        previous = button(MAP_X, 26, 18, Component.literal("<"), () -> changeDimension(-1));
        button(MAP_X + mapWidth - 70, 26, 47, tr("grid"), () -> gridVisible = !gridVisible);
        next = button(MAP_X + mapWidth - 18, 26, 18, Component.literal(">"), () -> changeDimension(1));
        button(sideX, 26, 34, tr("home"), this::centerOnPlayer);
        button(sideX + 41, 26, 33, Component.literal("−"), () -> zoom(1));
        button(sideX + 82, 26, 33, Component.literal("+"), () -> zoom(-1));

        buy = button(sideX, 104, SIDE_WIDTH, tr("buy"), () -> transact(RavenPackets.BUY));
        release = button(sideX, 124, SIDE_WIDTH, tr("release"), () -> transact(RavenPackets.RELEASE));
        waypointName = new EditBox(font, left + sideX, top + 157, SIDE_WIDTH, 16, tr("waypoint"));
        waypointName.setMaxLength(32);
        waypointName.setHint(tr("name"));
        waypointName.setValue(draft);
        addRenderableWidget(waypointName);
        point = button(sideX, 176, SIDE_WIDTH - 19, tr("add"), this::toggleWaypoint);
        nextPoint = button(sideX + SIDE_WIDTH - 16, 176, 16, Component.literal(">"), this::nextWaypoint);
        nextPoint.setTooltip(net.minecraft.client.gui.components.Tooltip.create(tr("next_waypoint")));
        button(sideX, 198, 56, tr("guilds"), () -> minecraft.gui.setScreen(new GuildScreen(this)));
        mode = button(sideX + 60, 198, 56, tr(claimMode ? "claim_mode_on" : "claim_mode"), () -> {
            claimMode = !claimMode;
            status = "";
            mode.setMessage(tr(claimMode ? "claim_mode_on" : "claim_mode"));
        });
        if (first && atPlayer) setInitialFocus(waypointName);
        updateButtons();
        refreshClaims();
    }

    private Button button(int x, int y, int width, Component label, Runnable onPress) {
        return addRenderableWidget(AstralWidgets.button(font, left + x, top + y, width, label, onPress));
    }

    private String currentDimension() {
        return RavenMap.dimension(minecraft.level);
    }

    private void centerOnPlayer() {
        dimension = currentDimension();
        centerX = minecraft.player.getBlockX();
        centerZ = minecraft.player.getBlockZ();
        select(centerX, centerZ);
        if (buy != null) refreshClaims();
    }

    private void changeDimension(int step) {
        var dims = dimensions;
        dimension = dims.get(Math.floorMod(dims.indexOf(dimension) + step, dims.size()));
        if (dimension.equals(currentDimension())) {
            centerOnPlayer();
        } else {
            var map = RavenClient.atlas.map(dimension);
            var markers = map.waypoints();
            var center = map.center();
            centerX = markers.isEmpty() ? center.x() : markers.getFirst().x();
            centerZ = markers.isEmpty() ? center.z() : markers.getFirst().z();
            select(centerX, centerZ);
            refreshClaims();
        }
    }

    private void zoom(int delta) {
        scale = Math.clamp(scale + delta, 0, SCALES.length - 1);
    }

    private ChunkPos selectedChunk() {
        return new ChunkPos(selectedX >> 4, selectedZ >> 4);
    }

    private void select(int x, int z) {
        selectedX = x;
        selectedZ = z;
        confirmation = 0;
        status = "";
        if (buy != null) updateButtons();
    }

    void refreshClaims() {
        if (dimension != null) {
            RavenClient.request(RavenPackets.ATLAS, dimension, new ChunkPos(centerX >> 4, centerZ >> 4), 0);
        }
    }

    String viewedDimension() {
        return dimension;
    }

    void focus(Territories.Claim claim) {
        dimension = claim.dimension();
        var chunk = ChunkPos.unpack(claim.chunk());
        centerX = chunk.x() * 16 + 8;
        centerZ = chunk.z() * 16 + 8;
        selectedX = centerX;
        selectedZ = centerZ;
        confirmation = 0;
        status = "";
    }

    private RavenPackets.View localView() {
        var view = RavenClient.view;
        return view != null && dimension.equals(view.dimension()) ? view : null;
    }

    private void updateButtons() {
        var selected = selectedChunk();
        var current = minecraft.player.chunkPosition();
        var view = localView();
        var claim = view == null ? null : view.claims().get(selected.pack());
        var map = RavenClient.atlas.map(dimension);
        boolean nearby = view != null && dimension.equals(currentDimension()) && Math.abs(selected.x() - current.x()) <= RavenMap.REACH
            && Math.abs(selected.z() - current.z()) <= RavenMap.REACH && !minecraft.player.isSpectator();
        buy.active = !waiting && nearby && claim == null && (map.contains(selected) || selected.equals(current));
        release.active = !waiting && nearby && claim != null && claim.release();
        buy.setMessage(tr(confirmation == RavenPackets.BUY ? "confirm_buy" : "buy"));
        release.setMessage(tr(confirmation == RavenPackets.RELEASE ? "confirm_release" : "release"));
        point.setMessage(tr(map.waypointAt(selectedX, selectedZ) == null ? "add" : "remove"));
        nextPoint.active = !map.waypoints().isEmpty();
        boolean hasOther = dimensions.size() > 1;
        previous.active = hasOther;
        next.active = hasOther;
    }

    private void transact(int action) {
        var view = localView();
        if (view == null) return;
        if ((action == RavenPackets.RELEASE || view.price() > 0) && confirmation != action) {
            confirmation = action;
            status = action == RavenPackets.RELEASE ? "ravenmap.status.no_refund" : "ravenmap.status.confirm";
            updateButtons();
            return;
        }
        waiting = true;
        waitingTicks = 0;
        confirmation = 0;
        RavenClient.request(action, dimension, selectedChunk(), view.price());
        updateButtons();
    }

    void response(String key) {
        if (!key.isEmpty()) {
            waiting = false;
            status = key;
        }
        if (buy != null) updateButtons();
    }

    private void nextWaypoint() {
        var map = RavenClient.atlas.map(dimension);
        var points = map.waypoints();
        if (points.isEmpty()) return;
        var current = map.waypointAt(selectedX, selectedZ);
        var next = points.get((points.indexOf(current) + 1) % points.size());
        centerX = next.x();
        centerZ = next.z();
        select(centerX, centerZ);
    }

    private void toggleWaypoint() {
        var map = RavenClient.atlas.map(dimension);
        var existing = map.waypointAt(selectedX, selectedZ);
        if (existing == null) {
            String name = waypointName.getValue().strip();
            Integer altitude = null;
            if (dimension.equals(currentDimension())) {
                if (selectedX == minecraft.player.getBlockX() && selectedZ == minecraft.player.getBlockZ()) {
                    altitude = minecraft.player.getBlockY();
                } else if (!minecraft.level.dimensionType().hasCeiling()
                    && minecraft.level.getChunkSource().getChunk(selectedX >> 4, selectedZ >> 4,
                        net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) != null) {
                    altitude = minecraft.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,
                        selectedX, selectedZ);
                }
            }
            var waypoint = new Atlas.Waypoint(name.isEmpty() ? tr("waypoint").getString() : name, selectedX, selectedZ, altitude);
            status = map.add(waypoint) ? "ravenmap.status.point_added" : "ravenmap.status.point_limit";
            waypointName.setValue("");
        } else {
            map.remove(existing);
            status = "ravenmap.status.point_removed";
        }
        updateButtons();
    }

    @Override public void tick() {
        if (waiting && ++waitingTicks >= 100) {
            waiting = false;
            status = "ravenmap.status.timeout";
        }
        updateButtons();
    }

    @Override public void removed() {
        strokeButton = 0;
        panButton = 0;
        painted.clear();
        lastStrokeChunk = null;
        if (raster != null) raster.close();
    }

    private boolean inside(double x, double y) {
        return x >= left + MAP_X && x < left + MAP_X + mapWidth && y >= top + MAP_Y && y < top + MAP_Y + mapHeight;
    }

    private ChunkPos chunkAt(double x, double y) {
        int zoom = SCALES[scale];
        return new ChunkPos((centerX + ((int) x - left - MAP_X - mapWidth / 2) * zoom) >> 4,
            (centerZ + ((int) y - top - MAP_Y - mapHeight / 2) * zoom) >> 4);
    }

    private void paint(double x, double y) {
        if (!inside(x, y)) {
            lastStrokeChunk = null;
            return;
        }
        var view = localView();
        if (view == null) return;
        var end = chunkAt(x, y);
        var start = lastStrokeChunk == null ? end : lastStrokeChunk;
        lastStrokeChunk = end;
        int dx = end.x() - start.x();
        int dz = end.z() - start.z();
        int steps = Math.max(1, Math.max(Math.abs(dx), Math.abs(dz)));
        var player = minecraft.player.chunkPosition();
        var map = RavenClient.atlas.map(dimension);
        for (int step = 0; step <= steps && painted.size() < RavenPackets.MAX_STROKE; step++) {
            var chunk = new ChunkPos(start.x() + (int) Math.round((double) dx * step / steps),
                start.z() + (int) Math.round((double) dz * step / steps));
            if (Math.abs(chunk.x() - player.x()) > RavenMap.REACH || Math.abs(chunk.z() - player.z()) > RavenMap.REACH) continue;
            var claim = view.claims().get(chunk.pack());
            boolean eligible = strokeButton == InputConstants.MOUSE_BUTTON_RIGHT ? claim != null && claim.release()
                : claim == null && (map.contains(chunk) || chunk.equals(player));
            if (eligible) painted.add(chunk.pack());
        }
    }

    private void finishStroke(boolean release) {
        var chunks = java.util.List.copyOf(painted);
        painted.clear();
        lastStrokeChunk = null;
        var view = localView();
        if (chunks.isEmpty() || view == null) {
            status = "ravenmap.status.stroke_empty";
            return;
        }
        var selected = ChunkPos.unpack(chunks.getLast());
        select(selected.x() * 16 + 8, selected.z() * 16 + 8);
        long price = release ? 0 : RavenMap.strokeCost(view.owned(), chunks.size(), view.unitPrice());
        var request = new RavenPackets.Stroke(dimension, release, price, chunks);
        if (price > 0) {
            minecraft.gui.setScreen(new net.minecraft.client.gui.screens.ConfirmScreen(confirmed -> {
                minecraft.gui.setScreen(this);
                if (confirmed) sendStroke(request);
            }, tr("stroke_title"), tr("stroke_confirm", chunks.size(), price)));
        } else {
            sendStroke(request);
        }
    }

    private void sendStroke(RavenPackets.Stroke request) {
        waiting = true;
        waitingTicks = 0;
        RavenClient.request(request);
        updateButtons();
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (inside(event.x(), event.y()) && (event.button() == InputConstants.MOUSE_BUTTON_LEFT
            || event.button() == InputConstants.MOUSE_BUTTON_RIGHT || event.button() == InputConstants.MOUSE_BUTTON_MIDDLE)) {
            if (claimMode && event.button() != InputConstants.MOUSE_BUTTON_MIDDLE) {
                if (!waiting && strokeButton == 0 && dimension.equals(currentDimension()) && !minecraft.player.isSpectator()) {
                    strokeButton = event.button();
                    status = "";
                    paint(event.x(), event.y());
                }
                return true;
            }
            panButton = event.button();
            panned = false;
            dragX = centerX;
            dragZ = centerZ;
            setFocused(null);
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (strokeButton != 0 && event.button() == strokeButton) {
            paint(event.x(), event.y());
            return true;
        }
        if (panButton != 0 && event.button() == panButton) {
            int zoom = SCALES[scale];
            dragX = Math.clamp(dragX - deltaX * zoom, -30_000_000, 30_000_000);
            dragZ = Math.clamp(dragZ - deltaY * zoom, -30_000_000, 30_000_000);
            panned |= Math.abs(dragX - centerX) >= zoom * 2 || Math.abs(dragZ - centerZ) >= zoom * 2;
            if (panned) {
                centerX = (int) Math.round(dragX);
                centerZ = (int) Math.round(dragZ);
            }
            return true;
        }
        return super.mouseDragged(event, deltaX, deltaY);
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if (strokeButton != 0 && event.button() == strokeButton) {
            paint(event.x(), event.y());
            boolean release = strokeButton == InputConstants.MOUSE_BUTTON_RIGHT;
            strokeButton = 0;
            finishStroke(release);
            return true;
        }
        if (panButton != 0 && event.button() == panButton) {
            int button = panButton;
            panButton = 0;
            if (panned) refreshClaims();
            if (!panned && button == InputConstants.MOUSE_BUTTON_LEFT && inside(event.x(), event.y())) {
                selectAt((int) event.x(), (int) event.y());
            }
            return true;
        }
        return super.mouseReleased(event);
    }

    private void selectAt(int x, int y) {
        int zoom = SCALES[scale];
        int mapX = x - left - MAP_X - mapWidth / 2;
        int mapZ = y - top - MAP_Y - mapHeight / 2;
        var marker = RavenClient.atlas.map(dimension).waypoints().stream()
            .filter(point -> Math.abs(Math.floorDiv(point.x() - centerX, zoom) - mapX) <= 3
                && Math.abs(Math.floorDiv(point.z() - centerZ, zoom) - mapZ) <= 3)
            .findFirst().orElse(null);
        if (marker == null) select(centerX + mapX * zoom, centerZ + mapZ * zoom);
        else select(marker.x(), marker.z());
    }

    @Override public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (strokeButton != 0) return true;
        if (inside(x, y) && scrollY != 0) {
            int previous = SCALES[scale];
            zoom(scrollY > 0 ? -1 : 1);
            int difference = previous - SCALES[scale];
            centerX = Math.clamp(centerX + ((int) x - left - MAP_X - mapWidth / 2) * difference, -30_000_000, 30_000_000);
            centerZ = Math.clamp(centerZ + ((int) y - top - MAP_Y - mapHeight / 2) * difference, -30_000_000, 30_000_000);
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (waypointName.isFocused() && event.isConfirmation()) {
            var map = RavenClient.atlas.map(dimension);
            if (map.waypointAt(selectedX, selectedZ) == null) toggleWaypoint();
            return true;
        }
        return super.keyPressed(event);
    }

    private void clipped(GuiGraphicsExtractor graphics, String text, int x, int y, int maxWidth, int color) {
        String visible = font.plainSubstrByWidth(text, maxWidth);
        graphics.text(font, visible, x, y, color);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        extractTransparentBackground(graphics);
        AstralWidgets.frame(graphics, left, top, width - left, height - top, width / 2);
        String label = dimension.startsWith("minecraft:") ? tr("dim." + dimension.substring(10)).getString() : dimension;
        if (label.startsWith("ravenmap.dim.")) label = dimension;
        label = font.plainSubstrByWidth(label, Math.max(0, mapWidth - 44));
        graphics.centeredText(font, label, left + MAP_X + mapWidth / 2, top + 31, RavenClient.INK);
        int x = left + MAP_X;
        int y = top + MAP_Y;
        var map = RavenClient.atlas.map(dimension);
        var view = localView();
        int zoom = SCALES[scale];
        graphics.fill(x - 3, y - 3, x + mapWidth + 3, y + mapHeight + 3, 0xff11181e);
        AstralWidgets.inset(graphics, x - 3, y - 3, mapWidth + 6, mapHeight + 6);
        raster.draw(graphics, map, x, y, centerX, centerZ, zoom, view, gridVisible || claimMode);
        graphics.enableScissor(x, y, x + mapWidth, y + mapHeight);
        var chunk = selectedChunk();
        int baseX = x + mapWidth / 2;
        int baseY = y + mapHeight / 2;
        if (inside(mouseX, mouseY) && (panButton == 0 || !panned) && zoom <= 8) {
            var hover = new ChunkPos((centerX + (mouseX - baseX) * zoom) >> 4,
                (centerZ + (mouseY - baseY) * zoom) >> 4);
            outlineChunk(graphics, hover, baseX, baseY, zoom, 0xffb7d1d2, false);
        }
        outlineChunk(graphics, chunk, baseX, baseY, zoom, RavenClient.GOLD, true);
        int paintColor = strokeButton == InputConstants.MOUSE_BUTTON_RIGHT ? 0xfff39378 : RavenClient.CYAN;
        for (long packed : painted) outlineChunk(graphics, ChunkPos.unpack(packed), baseX, baseY, zoom, paintColor, true);
        if (dimension.equals(currentDimension())) {
            int px = baseX + Math.floorDiv(minecraft.player.getBlockX() - centerX, zoom);
            int pz = baseY + Math.floorDiv(minecraft.player.getBlockZ() - centerZ, zoom);
            RavenClient.arrow(graphics, px, pz, minecraft.player.getYRot());
        }
        for (var marker : map.waypoints()) {
            int mx = baseX + Math.floorDiv(marker.x() - centerX, zoom);
            int mz = baseY + Math.floorDiv(marker.z() - centerZ, zoom);
            if (!inside(mx, mz)) continue;
            RavenClient.diamond(graphics, mx, mz, RavenClient.GOLD);
            if (Math.abs(mouseX - mx) <= 5 && Math.abs(mouseY - mz) <= 5) {
                graphics.text(font, marker.name(), Math.min(mx + 5, x + mapWidth - font.width(marker.name())),
                    mz - 10, RavenClient.GOLD);
            }
        }
        if (view != null) drawGuildLabels(graphics, view, baseX, baseY, zoom);
        graphics.disableScissor();

        int right = left + sideX;
        AstralWidgets.stone(graphics, right - 5, y - 2, SIDE_WIDTH + 10, mapHeight + 4);
        AstralWidgets.divider(graphics, right - 10, y - 2, mapHeight + 4);
        AstralWidgets.inset(graphics, right - 5, y - 2, SIDE_WIDTH + 10, mapHeight + 4);
        var global = RavenClient.view;
        graphics.text(font, tr("territories"), right, top + 52, RavenClient.CYAN);
        clipped(graphics, tr("owned", global.owned()).getString(), right, top + 63, SIDE_WIDTH, RavenClient.INK);
        clipped(graphics, tr("balance", global.balance()).getString(), right, top + 73, SIDE_WIDTH, RavenClient.GOLD);
        clipped(graphics, (global.price() == 0 ? tr("free", RavenMap.FREE - global.owned()) : tr("price", global.price()))
            .getString(), right, top + 83, SIDE_WIDTH, RavenClient.INK);
        var claim = view == null ? null : view.claims().get(chunk.pack());
        int chunkColor = claim == null ? RavenClient.INK : claim.mine() ? RavenClient.CYAN : 0xffe78663;
        String ownerName = claim == null || claim.guild() == null ? null : view.guildNames().get(claim.guild());
        String chunkLabel = ownerName == null ? tr("chunk", chunk.x(), chunk.z()).getString() : ownerName;
        clipped(graphics, chunkLabel, right, top + 93, SIDE_WIDTH, chunkColor);
        if (inside(mouseX, mouseY) && view != null) {
            long key = ChunkPos.pack((centerX + (mouseX - baseX) * zoom) >> 4,
                (centerZ + (mouseY - baseY) * zoom) >> 4);
            var hovered = view.claims().get(key);
            if (hovered != null && hovered.guild() != null) {
                graphics.setTooltipForNextFrame(font, Component.literal(view.guildNames().getOrDefault(hovered.guild(), "")),
                    mouseX, mouseY);
            }
        }
        graphics.text(font, tr("waypoint"), right, top + 145, RavenClient.CYAN);

        String footer = status.isEmpty() ? tr(claimMode ? "stroke_controls" : "controls").getString() : Component.translatable(status).getString();
        int footerWidth = Math.max(0, width / 2 - left - 54);
        int footerY = height - 18;
        graphics.fill(left + 24, footerY - 2, left + 29 + footerWidth, footerY + 10, 0xed111721);
        clipped(graphics, footer, left + 27, footerY, footerWidth, status.isEmpty() ? RavenClient.INK : RavenClient.GOLD);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }
    private void drawGuildLabels(GuiGraphicsExtractor graphics, RavenPackets.View view, int baseX,
                                 int baseY, int zoom) {
        var anchors = new java.util.LinkedHashMap<String, int[]>();
        for (var entry : view.claims().entrySet()) {
            var claim = entry.getValue();
            if (claim.guild() == null) continue;
            var chunk = ChunkPos.unpack(entry.getKey());
            int x = baseX + Math.floorDiv(chunk.x() * 16 + 8 - centerX, zoom);
            int y = baseY + Math.floorDiv(chunk.z() * 16 + 8 - centerZ, zoom);
            if (!inside(x, y)) continue;
            int distance = Math.abs(x - baseX) + Math.abs(y - baseY);
            int[] previous = anchors.get(claim.guild());
            if (previous == null || distance < previous[2]) {
                anchors.put(claim.guild(), new int[]{x, y, distance,
                    claim.mine() ? RavenClient.CYAN : 0xffffb894});
            }
        }
        var occupied = new java.util.ArrayList<int[]>();
        var closest = anchors.entrySet().stream().sorted(java.util.Comparator.comparingInt(entry -> entry.getValue()[2]))
            .toList();
        for (var entry : closest) {
            var anchor = entry.getValue();
            String label = font.plainSubstrByWidth(view.guildNames().getOrDefault(entry.getKey(), ""), 100);
            if (label.isEmpty() || mapWidth < font.width(label) + 8) continue;
            int half = font.width(label) / 2 + 4;
            int x = Math.clamp(anchor[0], left + MAP_X + half, left + MAP_X + mapWidth - half);
            int y = Math.max(top + MAP_Y + 2, anchor[1] - 14);
            if (occupied.stream().anyMatch(mark -> Math.abs(mark[0] - x) < mark[2] + half
                && Math.abs(mark[1] - y) < 13)) continue;
            graphics.fill(x - half, y - 1, x + half + 1, y + 10, 0xd009131f);
            graphics.centeredText(font, label, x, y, anchor[3]);
            occupied.add(new int[]{x, y, half});
            if (occupied.size() == 12) break;
        }
    }

    private void outlineChunk(GuiGraphicsExtractor graphics, ChunkPos chunk, int baseX, int baseY, int zoom,
                              int color, boolean selected) {
        int x = baseX - Math.floorDiv(centerX - chunk.x() * 16, zoom);
        int y = baseY - Math.floorDiv(centerZ - chunk.z() * 16, zoom);
        int size = Math.max(2, 16 / zoom);
        if (!inside(x + size / 2.0, y + size / 2.0)
            && !inside(x, y) && !inside(x + size - 1, y + size - 1)) return;
        if (selected) {
            graphics.fill(x, y, x + size, y + size, (color & 0x00ffffff) | 0x36000000);
            graphics.outline(x - 1, y - 1, size + 2, size + 2, 0xff19232a);
        }
        graphics.outline(x, y, size, size, color);
    }

}
