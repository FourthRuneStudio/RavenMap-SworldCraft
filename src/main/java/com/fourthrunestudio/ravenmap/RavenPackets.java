package com.fourthrunestudio.ravenmap;

import com.google.gson.Gson;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class RavenPackets {
    static final Gson JSON = new Gson();
    static final int REFRESH = 0;
    static final int BUY = 1;
    static final int RELEASE = 2;

    static final int ATLAS = 3;
    static final int DIRECTORY = 4;
    static final int CREATE_GUILD = 5;
    static final int JOIN_GUILD = 6;
    static final int LEAVE_GUILD = 7;
    static final int PAGE_SIZE = 6;
    static final int MAX_STROKE = 64;

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("3");
        registrar.playToClient(Response.TYPE, Response.CODEC);
        registrar.playToServer(Stroke.TYPE, Stroke.CODEC, (stroke, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                send(player, false, RavenMap.transactStroke(player, stroke));
            }
        });
        registrar.playToServer(Request.TYPE, Request.CODEC, (request, context) -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            var data = Territories.get(player.level());
            String status = switch (request.action()) {
                case BUY, RELEASE -> RavenMap.transact(player, request);
                case CREATE_GUILD, JOIN_GUILD, LEAVE_GUILD ->
                    "ravenmap.status." + data.guildAction(player.getUUID().toString(), request.action(), request.argument());
                default -> "";
            };
            send(player, false, status, request);
        });
    }

    static void send(ServerPlayer player, boolean open, String status) {
        send(player, open, status, null);
    }

    private static void send(ServerPlayer player, boolean open, String status, Request request) {
        var level = player.level();
        var data = Territories.get(level);
        String current = RavenMap.dimension(level);
        String dimension = current;
        String uuid = player.getUUID().toString();
        var guild = data.membership(uuid);
        var center = player.chunkPosition();
        int radius = RavenMap.REACH + 4;
        if (request != null && request.action() == ATLAS && ChunkPos.isValid(request.x(), request.z())
            && level.getServer().levelKeys().stream().anyMatch(key -> key.identifier().toString().equals(request.dimension()))) {
            dimension = request.dimension();
            center = new ChunkPos(request.x(), request.z());
            radius = 24;
        }
        Map<Long, ClaimView> nearby = new HashMap<>();
        Map<String, String> guildNames = new HashMap<>();
        for (int z = center.z() - radius; z <= center.z() + radius; z++) {
            for (int x = center.x() - radius; x <= center.x() + radius; x++) {
                long pos = ChunkPos.pack(x, z);
                String owner = data.owner(dimension, pos);
                if (owner == null) continue;
                Guild ownerGuild = data.guild(owner);
                String guildId = ownerGuild == null ? null : ownerGuild.id();
                if (ownerGuild != null) guildNames.put(guildId, ownerGuild.name());
                nearby.put(pos, new ClaimView(data.canBuild(owner, uuid), data.canRelease(owner, uuid), guildId));
            }
        }

        int page = 0;
        int pages = 0;
        List<GuildView> directory = List.of();
        if (request != null && request.action() >= DIRECTORY && request.action() <= LEAVE_GUILD) {
            var guilds = data.directory();
            pages = Math.max(1, (guilds.size() + PAGE_SIZE - 1) / PAGE_SIZE);
            page = Math.clamp(request.x(), 0, pages - 1);
            directory = guilds.stream().skip((long) page * PAGE_SIZE).limit(PAGE_SIZE)
                .map(entry -> new GuildView(entry.id(), entry.name(), entry.members().size(), data.count(entry.id()),
                    data.firstClaim(entry.id(), request.dimension()))).toList();
        }
        String owner = data.claimOwner(uuid);
        var view = new View(data.world, dimension, data.count(owner), RavenMap.cost(data, owner),
            RavenMap.balance(player), RavenMap.unitPrice(), nearby, guildNames, guild == null ? null : guild.id(),
            guild == null ? null : guild.name(), directory, page, pages);
        PacketDistributor.sendToPlayer(player, new Response(open, status, JSON.toJson(view)));
    }

    record ClaimView(boolean mine, boolean release, String guild) {}
    record GuildView(String id, String name, int members, int claims, Territories.Claim first) {}
    record View(String world, String dimension, int owned, int price, long balance, int unitPrice, Map<Long, ClaimView> claims,
                Map<String, String> guildNames, String guild, String guildName, List<GuildView> directory,
                int page, int pages) {}

    record Response(boolean open, String status, String json) implements CustomPacketPayload {
        static final Type<Response> TYPE = new Type<>(Identifier.fromNamespaceAndPath(RavenMap.ID, "view"));
        static final StreamCodec<FriendlyByteBuf, Response> CODEC = StreamCodec.of(
            (buf, response) -> {
                buf.writeBoolean(response.open);
                buf.writeUtf(response.status, 64);
                buf.writeUtf(response.json, 524288);
            },
            buf -> new Response(buf.readBoolean(), buf.readUtf(64), buf.readUtf(524288))
        );
        @Override public Type<Response> type() { return TYPE; }
    }

    record Stroke(String dimension, boolean release, long quote, List<Long> chunks) implements CustomPacketPayload {
        static final Type<Stroke> TYPE = new Type<>(Identifier.fromNamespaceAndPath(RavenMap.ID, "stroke"));
        static final StreamCodec<FriendlyByteBuf, Stroke> CODEC = StreamCodec.of(
            (buf, stroke) -> {
                buf.writeUtf(stroke.dimension, 512);
                buf.writeBoolean(stroke.release);
                buf.writeVarLong(stroke.quote);
                buf.writeVarInt(stroke.chunks.size());
                for (long chunk : stroke.chunks) buf.writeLong(chunk);
            },
            buf -> {
                String dimension = buf.readUtf(512);
                boolean release = buf.readBoolean();
                long quote = buf.readVarLong();
                int count = buf.readVarInt();
                if (count < 1 || count > MAX_STROKE) {
                    throw new io.netty.handler.codec.DecoderException("Invalid RavenMap stroke length");
                }
                var chunks = new java.util.ArrayList<Long>(count);
                for (int i = 0; i < count; i++) chunks.add(buf.readLong());
                return new Stroke(dimension, release, quote, chunks);
            });
        @Override public Type<Stroke> type() { return TYPE; }
    }

    record Request(int action, String dimension, int x, int z, int quotedCost, String argument) implements CustomPacketPayload {
        Request(int action, String dimension, int x, int z, int quotedCost) {
            this(action, dimension, x, z, quotedCost, "");
        }

        static final Type<Request> TYPE = new Type<>(Identifier.fromNamespaceAndPath(RavenMap.ID, "request"));
        static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.of(
            (buf, request) -> {
                buf.writeByte(request.action);
                buf.writeUtf(request.dimension, 512);
                buf.writeVarInt(request.x);
                buf.writeVarInt(request.z);
                buf.writeVarInt(request.quotedCost);
                buf.writeUtf(request.argument, 64);
            },
            buf -> new Request(buf.readUnsignedByte(), buf.readUtf(512), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readUtf(64))
        );
        @Override public Type<Request> type() { return TYPE; }
    }
}
