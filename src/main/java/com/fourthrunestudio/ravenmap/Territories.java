package com.fourthrunestudio.ravenmap;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

final class Territories extends SavedData {
    record Claim(String dimension, long chunk, String owner) {
        static final Codec<Claim> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("dimension").forGetter(Claim::dimension),
            Codec.LONG.fieldOf("chunk").forGetter(Claim::chunk),
            Codec.STRING.fieldOf("owner").forGetter(Claim::owner)
        ).apply(instance, Claim::new));
    }

    private static final Codec<Territories> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.STRING.fieldOf("world").forGetter(data -> data.world),
        Claim.CODEC.listOf().fieldOf("claims").forGetter(Territories::entries),
        Guild.CODEC.listOf().optionalFieldOf("guilds", List.of()).forGetter(data -> List.copyOf(data.guilds.values()))
    ).apply(instance, Territories::new));
    private static final SavedDataType<Territories> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath(RavenMap.ID, "territories"),
        Territories::create, CODEC,
        DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    final String world;
    private final Map<String, Map<Long, String>> dimensions = new HashMap<>();
    private final Map<String, Integer> counts = new HashMap<>();

    private final Map<String, Guild> guilds = new HashMap<>();
    private final Map<String, Guild> membership = new HashMap<>();
    private final Map<String, Map<String, java.util.Set<Long>>> guildLand = new HashMap<>();

    private Territories(String world, List<Claim> claims, List<Guild> guilds) {
        for (Guild guild : guilds) {
            this.guilds.put(guild.id(), guild);
            for (String member : guild.members()) membership.put(member, guild);
        }
        this.world = world;
        for (Claim claim : claims) {
            var chunks = dimensions.computeIfAbsent(claim.dimension(), key -> new HashMap<>());
            if (chunks.putIfAbsent(claim.chunk(), claim.owner()) == null) {
                counts.merge(claim.owner(), 1, Integer::sum);
                index(claim.owner(), claim.dimension(), claim.chunk(), true);
            }
        }
    }

    private static Territories create() {
        var data = new Territories(UUID.randomUUID().toString(), List.of(), List.of());
        data.setDirty();
        return data;
    }

    static Territories get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    private List<Claim> entries() {
        var result = new ArrayList<Claim>();
        dimensions.forEach((dimension, chunks) -> chunks.forEach(
            (chunk, owner) -> result.add(new Claim(dimension, chunk, owner))));
        return result;
    }

    String owner(String dimension, long chunk) {
        return dimensions.getOrDefault(dimension, Map.of()).get(chunk);
    }

    int count(String owner) {
        return counts.getOrDefault(owner, 0);
    }

    void claim(String dimension, ChunkPos chunk, String owner) {
        dimensions.computeIfAbsent(dimension, key -> new HashMap<>()).put(chunk.pack(), owner);
        counts.merge(owner, 1, Integer::sum);
        index(owner, dimension, chunk.pack(), true);
        setDirty();
    }

    void release(String dimension, ChunkPos chunk, String owner) {
        var chunks = dimensions.get(dimension);
        if (chunks != null && chunks.remove(chunk.pack(), owner)) {
            index(owner, dimension, chunk.pack(), false);
            counts.computeIfPresent(owner, (key, count) -> count == 1 ? null : count - 1);
            setDirty();
        }
    }
    private void index(String owner, String dimension, long chunk, boolean add) {
        if (!guilds.containsKey(owner)) return;
        var land = guildLand.computeIfAbsent(owner, key -> new HashMap<>());
        var chunks = land.computeIfAbsent(dimension, key -> new java.util.LinkedHashSet<>());
        if (add) {
            chunks.add(chunk);
        } else {
            chunks.remove(chunk);
            if (chunks.isEmpty()) land.remove(dimension);
            if (land.isEmpty()) guildLand.remove(owner);
        }
    }

    Guild guild(String id) { return guilds.get(id); }
    Guild membership(String player) { return membership.get(player); }

    String claimOwner(String player) {
        var guild = membership(player);
        return guild == null ? player : guild.id();
    }

    boolean canBuild(String owner, String player) {
        return owner.equals(player) || owner.equals(claimOwner(player));
    }

    boolean canRelease(String owner, String player) {
        var guild = guild(owner);
        return owner.equals(player) || guild != null && guild.leader().equals(player);
    }

    List<Guild> directory() {
        return guilds.values().stream().sorted(java.util.Comparator.comparing(Guild::name, String.CASE_INSENSITIVE_ORDER))
            .toList();
    }

    Claim firstClaim(String guild, String preferredDimension) {
        var land = guildLand.get(guild);
        if (land == null) return null;
        String dimension = land.containsKey(preferredDimension) ? preferredDimension
            : land.keySet().stream().sorted().findFirst().orElseThrow();
        return new Claim(dimension, land.get(dimension).iterator().next(), guild);
    }

    String guildAction(String player, int action, String argument) {
        Guild current = membership(player);
        if (action == RavenPackets.LEAVE_GUILD) {
            if (current == null) return "guild_required";
            if (current.leader().equals(player)) {
                if (current.members().size() > 1 || count(current.id()) > 0) return "guild_not_empty";
                guilds.remove(current.id());
            }
            current.members().remove(player);
            membership.remove(player);
            setDirty();
            return "guild_left";
        }
        if (current != null) return "guild_already";
        if (action == RavenPackets.CREATE_GUILD) {
            String name = argument.strip();
            if (!name.matches("[\\p{L}\\p{N}][\\p{L}\\p{N} _'-]{1,23}")) return "guild_bad_name";
            if (guilds.values().stream().anyMatch(guild -> guild.name().equalsIgnoreCase(name))) return "guild_name_taken";
            current = new Guild("guild:" + UUID.randomUUID(), name, player, List.of(player));
            guilds.put(current.id(), current);
        } else {
            current = guild(argument);
            if (current == null) return "guild_missing";
            if (current.members().size() >= 100) return "guild_full";
            current.members().add(player);
        }
        membership.put(player, current);
        setDirty();
        return action == RavenPackets.CREATE_GUILD ? "guild_created" : "guild_joined";
    }

}
