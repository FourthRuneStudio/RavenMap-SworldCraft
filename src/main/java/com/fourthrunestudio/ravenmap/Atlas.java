package com.fourthrunestudio.ravenmap;

import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

final class Atlas {
    private static final int GRID = 16;
    private static final int OLD_GRID = 4;
    private static final int SAMPLES = GRID * GRID;
    private static final int RECORD_BYTES = Long.BYTES + SAMPLES * Integer.BYTES;
    private static final int RADIUS = 12;
    private static final List<ChunkPos> OFFSETS = offsets();

    record Waypoint(String name, int x, int z, Integer y) {
        Waypoint(String name, int x, int z) {
            this(name, x, z, null);
        }
    }

    private final Path folder;
    private final Map<String, Dimension> maps = new HashMap<>();
    private int scan;

    Atlas(Path folder) {
        this.folder = folder;
    }

    private static List<ChunkPos> offsets() {
        var result = new ArrayList<ChunkPos>();
        result.add(new ChunkPos(0, 0));
        for (int r = 1; r <= RADIUS; r++) {
            for (int z = -r; z <= r; z++) {
                for (int x = -r; x <= r; x++) {
                    if (Math.max(Math.abs(x), Math.abs(z)) == r) result.add(new ChunkPos(x, z));
                }
            }
        }
        return List.copyOf(result);
    }

    void resetScan() {
        scan = 0;
    }

    Dimension map(String dimension) {
        return maps.computeIfAbsent(dimension, id -> {
            String name = Base64.getUrlEncoder().withoutPadding().encodeToString(id.getBytes(StandardCharsets.UTF_8));
            return new Dimension(folder.resolve(name));
        });
    }

    List<String> dimensions(String current) {
        var names = new TreeSet<>(maps.keySet());
        names.add(current);
        if (Files.isDirectory(folder)) {
            try (var dirs = Files.list(folder)) {
                dirs.filter(Files::isDirectory).forEach(path -> {
                    try {
                        names.add(new String(Base64.getUrlDecoder().decode(path.getFileName().toString()),
                            StandardCharsets.UTF_8));
                    } catch (IllegalArgumentException ignored) {
                        // Ignore unrelated folders.
                    }
                });
            } catch (IOException error) {
                RavenMap.LOG.warn("Could not list RavenMap dimensions", error);
            }
        }
        return List.copyOf(names);
    }

    void sample(ClientLevel level, ChunkPos center, int playerY) {
        var target = map(RavenMap.dimension(level));
        target.center = center;
        var pos = new BlockPos.MutableBlockPos();
        boolean roof = level.dimensionType().hasCeiling();
        for (int index = 0; index < 6; index++) {
            var offset = OFFSETS.get(scan++ % OFFSETS.size());
            int cx = center.x() + offset.x();
            int cz = center.z() + offset.z();
            var chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
            if (chunk == null) continue;
            int[] colors = new int[SAMPLES];
            for (int dz = 0; dz < GRID; dz++) {
                for (int dx = 0; dx < GRID; dx++) {
                    int lx = dx;
                    int lz = dz;
                    int surface = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz);
                    int y = roof ? Math.min(playerY + 2, surface) : surface;
                    int min = Math.max(level.getMinY(), y - 16);
                    MapColor color = MapColor.NONE;
                    while (y >= min && color == MapColor.NONE) {
                        pos.set(cx * 16 + lx, y, cz * 16 + lz);
                        color = chunk.getBlockState(pos).getMapColor(level, pos);
                        y--;
                    }
                    if (color == MapColor.NONE) {
                        colors[dz * GRID + dx] = 0xff17232d;
                        continue;
                    }
                    int worldX = cx * 16 + lx;
                    int worldZ = cz * 16 + lz;
                    int slope = 0;
                    if (!roof && color != MapColor.WATER) {
                        int west = lx == 0 ? surfaceHeight(level, worldX - 1, worldZ, surface)
                            : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx - 1, lz);
                        int north = lz == 0 ? surfaceHeight(level, worldX, worldZ - 1, surface)
                            : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz - 1);
                        slope = Math.clamp((surface - north) * 2 + surface - west, -4, 4);
                    }
                    colors[dz * GRID + dx] = color == MapColor.WATER ? 0xff335b78
                        : terrainColor(color.calculateARGBColor(MapColor.Brightness.NORMAL), slope, worldX, worldZ);
                }
            }
            long key = ChunkPos.pack(cx, cz);
            if (!Arrays.equals(target.tiles.get(key), colors)) {
                target.tiles.put(key, colors);
                target.legacyTiles.remove(key);
                target.dirty.put(key, colors);
                target.revision++;
            }
        }
        if (scan >= OFFSETS.size()) scan %= OFFSETS.size();
    }

    private static int surfaceHeight(ClientLevel level, int x, int z, int fallback) {
        var chunk = level.getChunkSource().getChunk(x >> 4, z >> 4, ChunkStatus.FULL, false);
        return chunk == null ? fallback : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
    }

    private static int terrainColor(int base, int slope, int x, int z) {
        int r = base >> 16 & 255;
        int g = base >> 8 & 255;
        int b = base & 255;
        int grey = (r * 3 + g * 6 + b) / 10;
        int shading = slope * 8 + Math.floorMod(x * 13 ^ z * 17, 7) - 3;
        r = Math.clamp((r * 4 + grey) / 5 + shading, 10, 255);
        g = Math.clamp((g * 4 + grey) / 5 + shading, 13, 255);
        b = Math.clamp((b * 4 + grey) / 5 + shading + 4, 18, 255);
        return 0xff000000 | r << 16 | g << 8 | b;
    }

    void flush() {
        maps.values().forEach(Dimension::flush);
    }

    static final class Dimension {
        private static final int WAYPOINT_LIMIT = 128;
        private final Path folder;
        private final Map<Long, int[]> tiles = new HashMap<>();
        private final Map<Long, int[]> legacyTiles = new HashMap<>();
        private final Map<Long, int[]> dirty = new HashMap<>();
        private final Map<Long, Long> tileOffsets = new HashMap<>();
        private List<Waypoint> waypoints = new ArrayList<>();
        private boolean pointsDirty;
        long revision;
        private ChunkPos center = new ChunkPos(0, 0);

        Dimension(Path folder) {
            this.folder = folder;
            readTerrain(folder.resolve("terrain-detail.bin"), GRID, tiles, tileOffsets);
            readTerrain(folder.resolve("terrain.bin"), OLD_GRID, legacyTiles, null);
            if (Files.isRegularFile(folder.resolve("waypoints.json"))) {
                try (var reader = Files.newBufferedReader(folder.resolve("waypoints.json"))) {
                    List<Waypoint> loaded = RavenPackets.JSON.fromJson(reader, new TypeToken<List<Waypoint>>() {});
                    if (loaded != null) loaded.stream().filter(point -> point != null && point.name() != null)
                        .limit(WAYPOINT_LIMIT).forEach(waypoints::add);
                } catch (IOException | RuntimeException error) {
                    RavenMap.LOG.warn("Could not read RavenMap waypoints", error);
                }
            }
        }

        private void readTerrain(Path path, int resolution, Map<Long, int[]> destination,
                                 Map<Long, Long> offsets) {
            if (!Files.isRegularFile(path)) return;
            int samples = resolution * resolution;
            int bytes = Long.BYTES + samples * Integer.BYTES;
            try (var file = new RandomAccessFile(path.toFile(), "r")) {
                long length = file.length();
                while (file.getFilePointer() + bytes <= length) {
                    long position = file.getFilePointer();
                    long key = file.readLong();
                    int[] colors = new int[samples];
                    for (int i = 0; i < samples; i++) {
                        int color = file.readInt();
                        colors[i] = resolution == OLD_GRID ? legacyColor(color) : color;
                    }
                    if (tiles.isEmpty() && legacyTiles.isEmpty()) center = ChunkPos.unpack(key);
                    if (offsets == null && tiles.containsKey(key)) continue;
                    destination.put(key, colors);
                    if (offsets != null) offsets.put(key, position);
                }
            } catch (IOException error) {
                RavenMap.LOG.warn("Could not read RavenMap terrain", error);
            }
        }

        private static int legacyColor(int color) {
            if (color == 0xff141e24) return 0xff17232d;
            if ((color >> 16 & 255) == (color >> 8 & 255)
                && (color & 255) > (color >> 8 & 255) * 2) return 0xff335b78;
            return terrainColor(color, 0, 0, 0);
        }

        int color(int x, int z) {
            long key = ChunkPos.pack(x >> 4, z >> 4);
            var detailed = tiles.get(key);
            if (detailed != null) {
                int color = detailed[(z & 15) * GRID + (x & 15)];
                return color == 0xff17232d ? 0 : color;
            }
            var legacy = legacyTiles.get(key);
            if (legacy != null) {
                int color = legacy[((z & 15) / 4) * OLD_GRID + (x & 15) / 4];
                return color == 0xff17232d ? 0 : color;
            }
            return 0;
        }

        Waypoint center() {
            return new Waypoint("", center.x() * 16 + 8, center.z() * 16 + 8);
        }

        boolean contains(ChunkPos chunk) {
            return tiles.containsKey(chunk.pack()) || legacyTiles.containsKey(chunk.pack());
        }

        List<Waypoint> waypoints() {
            return java.util.Collections.unmodifiableList(waypoints);
        }

        Waypoint waypointAt(int x, int z) {
            return waypoints.stream().filter(point -> Math.abs((long) point.x() - x) <= 6
                && Math.abs((long) point.z() - z) <= 6).findFirst().orElse(null);
        }

        boolean add(Waypoint waypoint) {
            if (waypoints.size() >= WAYPOINT_LIMIT) return false;
            waypoints.add(waypoint);
            pointsDirty = true;
            flushWaypoints();
            return true;
        }

        void remove(Waypoint waypoint) {
            waypoints.remove(waypoint);
            pointsDirty = true;
            flushWaypoints();
        }

        private void flush() {
            if (!dirty.isEmpty()) {
                try {
                    Files.createDirectories(folder);
                    try (var file = new RandomAccessFile(folder.resolve("terrain-detail.bin").toFile(), "rw")) {
                        long end = file.length() / RECORD_BYTES * RECORD_BYTES;
                        file.setLength(end);
                        for (var entry : dirty.entrySet()) {
                            Long position = tileOffsets.get(entry.getKey());
                            file.seek(position == null ? end : position);
                            file.writeLong(entry.getKey());
                            for (int color : entry.getValue()) file.writeInt(color);
                            if (position == null) {
                                tileOffsets.put(entry.getKey(), end);
                                end += RECORD_BYTES;
                            }
                        }
                    }
                    dirty.clear();
                } catch (IOException error) {
                    RavenMap.LOG.warn("Could not save RavenMap terrain", error);
                }
            }
            flushWaypoints();
        }

        private void flushWaypoints() {
            if (!pointsDirty) return;
            try {
                Files.createDirectories(folder);
                Path temp = folder.resolve("waypoints.tmp");
                try (var writer = Files.newBufferedWriter(temp)) {
                    RavenPackets.JSON.toJson(waypoints, writer);
                }
                Files.move(temp, folder.resolve("waypoints.json"), StandardCopyOption.REPLACE_EXISTING);
                pointsDirty = false;
            } catch (IOException error) {
                RavenMap.LOG.warn("Could not save RavenMap waypoints", error);
            }
        }
    }
}
