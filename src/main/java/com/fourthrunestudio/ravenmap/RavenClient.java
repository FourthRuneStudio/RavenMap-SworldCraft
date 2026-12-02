package com.fourthrunestudio.ravenmap;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

@EventBusSubscriber(modid = RavenMap.ID, value = Dist.CLIENT)
public final class RavenClient {
    static final int CYAN = 0xff92f3f0;
    static final int INK = 0xffeee6d4;
    static final int GOLD = 0xffefc985;
    static final Identifier RING = asset("ring");
    private static final KeyMapping OPEN = new KeyMapping("key.ravenmap.open", 
        InputConstants.KEY_M, KeyMapping.Category.MISC);
    private static final KeyMapping POINT = new KeyMapping("key.ravenmap.waypoint", 
        InputConstants.KEY_B, KeyMapping.Category.MISC);
    private static final Raster HUD = new Raster("hud", 96, 96, true);

    static Atlas atlas;
    static RavenPackets.View view;
    private static String world;
    private static ChunkPos lastChunk;
    private static String lastDimension;
    private static int ticks;

    static Identifier asset(String name) {
        return Identifier.fromNamespaceAndPath(RavenMap.ID, "textures/gui/" + name + ".png");
    }

    @SubscribeEvent
    public static void keys(RegisterKeyMappingsEvent event) {
        event.register(OPEN);
        event.register(POINT);
    }

    @SubscribeEvent
    public static void packets(RegisterClientPayloadHandlersEvent event) {
        event.register(RavenPackets.Response.TYPE, (response, context) -> {
            var client = Minecraft.getInstance();
            if (client.player == null) return;
            RavenPackets.View incoming = RavenPackets.JSON.fromJson(response.json(), RavenPackets.View.class);
            if (!incoming.world().equals(world)) {
                if (atlas != null) atlas.flush();
                world = UUID.fromString(incoming.world()).toString();
                atlas = new Atlas(client.gameDirectory.toPath().resolve("ravenmap").resolve(world)
                    .resolve(client.player.getUUID().toString()));
            }
            view = incoming;
            if (response.open()) client.gui.setScreen(new RavenScreen(false));
            else if (client.gui.screen() instanceof RavenScreen screen) screen.response(response.status());
            else if (client.gui.screen() instanceof GuildScreen screen) screen.response(response.status());
        });
    }

    @SubscribeEvent
    public static void leave(ClientPlayerNetworkEvent.LoggingOut event) {
        if (atlas != null) atlas.flush();
        HUD.close();
        atlas = null;
        view = null;
        world = null;
        lastDimension = null;
        lastChunk = null;
        ticks = 0;
    }

    static void request(int action, String dimension, ChunkPos chunk, int price) {
        request(new RavenPackets.Request(action, dimension, chunk.x(), chunk.z(), price));
    }

    static void request(net.minecraft.network.protocol.common.custom.CustomPacketPayload request) {
        if (Minecraft.getInstance().getConnection() != null) ClientPacketDistributor.sendToServer(request);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null) return;
        var player = client.player;
        var chunk = player.chunkPosition();
        String dimension = RavenMap.dimension(client.level);
        boolean changedDimension = !dimension.equals(lastDimension);
        if (changedDimension || !chunk.equals(lastChunk)) {
            if (atlas != null) atlas.resetScan();
            lastChunk = chunk;
            lastDimension = dimension;
        }
        ticks++;
        if (changedDimension || ticks % 40 == 1) {
            if (client.gui.screen() instanceof RavenScreen screen) screen.refreshClaims();
            else if (client.gui.screen() instanceof GuildScreen screen) screen.refresh();
            else request(RavenPackets.REFRESH, dimension, chunk, 0);
        }
        if (atlas != null) {
            atlas.sample(client.level, chunk, player.getBlockY());
            if (ticks % 200 == 0) atlas.flush();
        }
        boolean open = OPEN.consumeClick();
        boolean point = POINT.consumeClick();
        if (client.gui.screen() == null && atlas != null && (open || point)) {
            client.gui.setScreen(new RavenScreen(point));
        }
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post event) {
        var client = Minecraft.getInstance();
        if (atlas == null || client.player == null || client.level == null
            || client.gui.screen() instanceof RavenScreen || client.gui.screen() instanceof GuildScreen) return;
        var player = client.player;
        var graphics = event.getGuiGraphics();
        var map = atlas.map(RavenMap.dimension(client.level));
        int left = graphics.guiWidth() - 116;
        int top = 17;
        int cx = player.getBlockX();
        int cz = player.getBlockZ();
        HUD.draw(graphics, map, left, top, cx, cz, 2, null, false);
        var closest = map.waypoints().stream().min(java.util.Comparator.comparingDouble(
            point -> Math.hypot((double) point.x() - cx, (double) point.z() - cz))).orElse(null);
        for (var point : map.waypoints()) {
            double dx = (point.x() - cx) / 2.0;
            double dz = (point.z() - cz) / 2.0;
            double distance = Math.hypot(dx, dz);
            if (distance > 41 && point != closest) continue;
            double factor = distance > 41 ? 41 / distance : 1;
            diamond(graphics, left + 48 + (int) Math.round(dx * factor),
                top + 48 + (int) Math.round(dz * factor), GOLD);
        }
        arrow(graphics, left + 48, top + 48, player.getYRot());
        graphics.blit(RING, left - 12, top - 12, left + 108, top + 108, 0, 1, 0, 1);
        graphics.centeredText(client.font, "N", left + 48, top - 4, INK);
        if (client.gui.screen() == null) drawWaypoints(client, graphics, map);
    }

    private static void drawWaypoints(Minecraft client, GuiGraphicsExtractor graphics, Atlas.Dimension map) {
        var camera = client.gameRenderer.mainCamera();
        if (!camera.isInitialized() || map.waypoints().isEmpty()) return;
        var origin = camera.position();
        var forward = camera.forwardVector();
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        var nearest = map.waypoints().stream().sorted(java.util.Comparator.comparingDouble(point ->
            Math.hypot(point.x() - origin.x, point.z() - origin.z))).toList();
        var drawn = new java.util.ArrayList<int[]>();
        for (var point : nearest) {
            double y = point.y() == null ? client.player.getY() + 1.5 : point.y() + 1.5;
            Vec3 location = new Vec3(point.x() + 0.5, y, point.z() + 0.5);
            Vec3 offset = location.subtract(origin);
            if (offset.x * forward.x() + offset.y * forward.y() + offset.z * forward.z() <= 0.2) continue;
            Vec3 projected = client.gameRenderer.projectPointToScreen(location);
            if (!Double.isFinite(projected.x) || !Double.isFinite(projected.y)
                || Math.abs(projected.x) > 1 || Math.abs(projected.y) > 1) continue;
            int x = (int) ((projected.x + 1.0) * width / 2.0);
            int screenY = (int) ((1.0 - projected.y) * height / 2.0);
            if (screenY < 18 || screenY > height - 45 || (x > width - 122 && screenY < 127)) continue;
            long distance = Math.round(offset.length());
            String label = client.font.plainSubstrByWidth(point.name(), 110) + " · " + distance + " m";
            int half = client.font.width(label) / 2 + 5;
            int labelX = Math.clamp(x, half, Math.max(half, width - half));
            if (drawn.stream().anyMatch(marker -> Math.abs(marker[0] - labelX) < marker[2] + half
                && Math.abs(marker[1] - screenY) < 17)) continue;
            diamond(graphics, x, screenY, GOLD);
            graphics.fill(labelX - half, screenY - 17, labelX + half + 1, screenY - 5, 0xb3081522);
            graphics.centeredText(client.font, label, labelX, screenY - 15, GOLD);
            drawn.add(new int[]{labelX, screenY, half});
            if (drawn.size() == 5) break;
        }
    }

    static void diamond(GuiGraphicsExtractor graphics, int x, int y, int color) {
        graphics.fill(x - 1, y - 3, x + 2, y + 4, 0xff13191a);
        graphics.fill(x - 3, y - 1, x + 4, y + 2, 0xff13191a);
        graphics.fill(x, y - 2, x + 1, y + 3, color);
        graphics.fill(x - 2, y, x + 3, y + 1, color);
        graphics.fill(x - 1, y - 1, x + 2, y + 2, color);
    }

    static void arrow(GuiGraphicsExtractor graphics, int x, int y, float yaw) {
        double heading = Math.toRadians(yaw);
        double sin = Math.sin(heading);
        double cos = Math.cos(heading);
        for (int length = -3; length <= 6; length++) {
            int half = length > 0 ? (6 - length) / 2 : 2;
            for (int side = -half; side <= half; side++) {
                int px = x + (int) Math.round(-sin * length + cos * side);
                int py = y + (int) Math.round(cos * length + sin * side);
                graphics.fill(px, py, px + 1, py + 1, length == 6 || Math.abs(side) == half ? INK : CYAN);
            }
        }
    }

    static final class Raster {
        private final Identifier id;
        private final int width;
        private final int height;
        private final boolean circular;
        private DynamicTexture texture;
        private Atlas.Dimension lastMap;
        private RavenPackets.View lastClaims;
        private long revision;
        private int x;
        private int z;
        private int zoom;
        private boolean gridVisible;

        Raster(String name, int width, int height, boolean circular) {
            id = Identifier.fromNamespaceAndPath(RavenMap.ID, "dynamic/" + name);
            this.width = width;
            this.height = height;
            this.circular = circular;
        }

        void draw(GuiGraphicsExtractor graphics, Atlas.Dimension map, int left, int top,
                  int x, int z, int zoom, RavenPackets.View claims, boolean gridVisible) {
            if (texture == null) {
                texture = new DynamicTexture(id.toString(), width, height, true);
                Minecraft.getInstance().getTextureManager().register(id, texture);
            }
            if (lastMap != map || revision != map.revision || this.x != x || this.z != z
                || this.zoom != zoom || this.gridVisible != gridVisible || lastClaims != claims) {
                lastMap = map;
                revision = map.revision;
                this.x = x;
                this.z = z;
                this.zoom = zoom;
                this.gridVisible = gridVisible;
                lastClaims = claims;
                var pixels = texture.getPixels();
                int half = width / 2;
                for (int row = 0; row < height; row++) {
                    int dz = row - height / 2;
                    int wz = z + dz * zoom;
                    for (int column = 0; column < width; column++) {
                        int dx = column - half;
                        int wx = x + dx * zoom;
                        if (circular && dx * dx + dz * dz > half * half) {
                            pixels.setPixel(column, row, 0);
                            continue;
                        }
                        int color = map.color(wx, wz);
                        if (color == 0) {
                            color = AstralSky.color(Math.floorDiv(x, zoom) + dx, Math.floorDiv(z, zoom) + dz);
                            if (zoom <= 4 && (map.color(wx - zoom, wz) != 0 || map.color(wx, wz + zoom) != 0)) {
                                color = tint(color, 0xff478fa5);
                            }
                        }
                        int grid = zoom <= 4 ? 16 : zoom <= 8 ? 64 : 256;
                        boolean edge = Math.floorMod(wx, grid) < zoom || Math.floorMod(wz, grid) < zoom;
                        var claim = claims == null ? null : claims.claims().get(ChunkPos.pack(wx >> 4, wz >> 4));
                        if (claim != null) {
                            int accent = claim.mine() ? CYAN : 0xffe78663;
                            color = zoom <= 4 && edge ? accent : tint(color, accent);
                        } else if (gridVisible && edge) {
                            color = tint(color, 0xff456171);
                        }
                        pixels.setPixel(column, row, color);
                    }
                }
                texture.upload();
            }
            graphics.blit(id, left, top, left + width, top + height, 0, 1, 0, 1);
        }

        private static int tint(int base, int accent) {
            int r = ((base >> 16 & 255) * 3 + (accent >> 16 & 255)) / 4;
            int g = ((base >> 8 & 255) * 3 + (accent >> 8 & 255)) / 4;
            int b = ((base & 255) * 3 + (accent & 255)) / 4;
            return 0xff000000 | r << 16 | g << 8 | b;
        }

        void close() {
            if (texture != null) Minecraft.getInstance().getTextureManager().release(id);
            texture = null;
            lastMap = null;
            lastClaims = null;
        }
    }
}
