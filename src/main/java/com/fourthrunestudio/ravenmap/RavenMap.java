package com.fourthrunestudio.ravenmap;

import com.mojang.logging.LogUtils;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.slf4j.Logger;

@Mod(RavenMap.ID)
public final class RavenMap {
    static final String ID = "ravenmap";
    static final Logger LOG = LogUtils.getLogger();
    static final int FREE = 20;
    static final int REACH = 8;
    private static final Identifier BALANCE = Identifier.fromNamespaceAndPath("runepurse", "balance");
    private static final ModConfigSpec CONFIG;
    private static final ModConfigSpec.IntValue PRICE;

    static {
        var builder = new ModConfigSpec.Builder();
        PRICE = builder.comment("RunePurse coins per claim after the 20 free territories.")
            .defineInRange("pricePerChunk", 100, 1, Integer.MAX_VALUE);
        CONFIG = builder.build();
    }

    public RavenMap(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.LOCAL, CONFIG);
        modBus.addListener(RavenPackets::register);
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(RavenMap::commands);
        bus.addListener(RavenMap::breakBlock);
        bus.addListener(RavenMap::place);
        bus.addListener(RavenMap::multiPlace);
        bus.addListener(RavenMap::interact);
        bus.addListener(RavenMap::explode);
        bus.addListener(RavenMap::piston);
    }

    private static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ravenmap").executes(context -> {
            RavenPackets.send(context.getSource().getPlayerOrException(), true, "");
            return 1;
        }));
    }

    static String dimension(Level level) {
        return level.dimension().identifier().toString();
    }

    @SuppressWarnings("unchecked")
    private static AttachmentType<Long> wallet() {
        return (AttachmentType<Long>) NeoForgeRegistries.ATTACHMENT_TYPES.getValue(BALANCE);
    }

    static long balance(ServerPlayer player) {
        var wallet = wallet();
        return wallet == null ? 0 : ((IAttachmentHolder) player).getData(wallet);
    }

    static int cost(Territories data, String owner) {
        return data.count(owner) < FREE ? 0 : PRICE.get();
    }

    static int unitPrice() {
        return PRICE.get();
    }

    static long strokeCost(int owned, int added, int unitPrice) {
        return (long) Math.max(0, added - Math.max(0, FREE - owned)) * unitPrice;
    }

    private static boolean claimReach(ServerPlayer player, ChunkPos chunk) {
        var here = player.chunkPosition();
        return chunk.isValid() && Math.abs((long) chunk.x() - here.x()) <= REACH
            && Math.abs((long) chunk.z() - here.z()) <= REACH
            && player.level().getWorldBorder().isWithinBounds(chunk);
    }

    static String transactStroke(ServerPlayer player, RavenPackets.Stroke stroke) {
        var level = player.level();
        String dimension = dimension(level);
        if (player.isSpectator() || !dimension.equals(stroke.dimension())) return "ravenmap.status.range";
        var data = Territories.get(level);
        String playerId = player.getUUID().toString();
        String owner = data.claimOwner(playerId);
        var chunks = new java.util.LinkedHashSet<>(stroke.chunks());
        if (chunks.isEmpty() || chunks.size() > RavenPackets.MAX_STROKE) return "ravenmap.status.stroke_empty";
        for (long packed : chunks) {
            var chunk = ChunkPos.unpack(packed);
            if (!claimReach(player, chunk)) return "ravenmap.status.range";
            String existing = data.owner(dimension, packed);
            if (stroke.release()) {
                if (existing == null || !data.canRelease(existing, playerId)) return "ravenmap.status.not_yours";
            } else {
                if (existing != null) return "ravenmap.status.owned";
                if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null) return "ravenmap.status.range";
            }
        }
        if (stroke.release()) {
            for (long packed : chunks) data.release(dimension, ChunkPos.unpack(packed), data.owner(dimension, packed));
            return "ravenmap.status.stroke_released";
        }
        long price = strokeCost(data.count(owner), chunks.size(), unitPrice());
        if (stroke.quote() != price) return "ravenmap.status.price_changed";
        if (price > 0) {
            var wallet = wallet();
            long balance = balance(player);
            if (wallet == null || balance < price) return "ravenmap.status.funds";
            ((IAttachmentHolder) player).setData(wallet, balance - price);
        }
        for (long packed : chunks) data.claim(dimension, ChunkPos.unpack(packed), owner);
        return "ravenmap.status.stroke_claimed";
    }

    static String transact(ServerPlayer player, RavenPackets.Request request) {
        ServerLevel level = player.level();
        String dimension = dimension(level);
        var chunk = new ChunkPos(request.x(), request.z());
        if (player.isSpectator() || !dimension.equals(request.dimension()) || !claimReach(player, chunk)) {
            return "ravenmap.status.range";
        }

        var data = Territories.get(level);
        String owner = player.getUUID().toString();
        String existing = data.owner(dimension, chunk.pack());
        if (request.action() == RavenPackets.RELEASE) {
            if (existing == null || !data.canRelease(existing, owner)) return "ravenmap.status.not_yours";
            data.release(dimension, chunk, existing);
            return "ravenmap.status.released";
        }

        if (existing != null) return "ravenmap.status.owned";
        if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null) return "ravenmap.status.range";
        owner = data.claimOwner(owner);
        int cost = cost(data, owner);
        if (request.quotedCost() != cost) return "ravenmap.status.price_changed";
        if (cost > 0) {
            var wallet = wallet();
            long balance = balance(player);
            if (wallet == null || balance < cost) return "ravenmap.status.funds";
            ((IAttachmentHolder) player).setData(wallet, balance - cost);
        }
        data.claim(dimension, chunk, owner);
        return "ravenmap.status.claimed";
    }

    private static boolean blocked(Level level, BlockPos pos, Entity entity) {
        if (!(level instanceof ServerLevel serverLevel)) return false;
        var data = Territories.get(serverLevel);
        String owner = data.owner(dimension(level), ChunkPos.pack(pos));
        return owner != null && (entity == null || !data.canBuild(owner, entity.getUUID().toString()));
    }

    private static void breakBlock(BreakBlockEvent event) {
        if (event.getLevel() instanceof Level level && blocked(level, event.getPos(), event.getPlayer())) {
            event.setCanceled(true);
            event.getPlayer().sendOverlayMessage(Component.translatable("ravenmap.status.protected"));
        }
    }

    private static void place(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof Level level && blocked(level, event.getPos(), event.getEntity())) {
            event.setCanceled(true);
        }
    }

    private static void multiPlace(BlockEvent.EntityMultiPlaceEvent event) {
        if (event.getLevel() instanceof Level level && event.getReplacedBlockSnapshots().stream()
            .anyMatch(snapshot -> blocked(level, snapshot.getPos(), event.getEntity()))) {
            event.setCanceled(true);
        }
    }

    private static void interact(PlayerInteractEvent.RightClickBlock event) {
        var player = event.getEntity();
        if (blocked(player.level(), event.getPos(), player)
            || blocked(player.level(), event.getPos().relative(event.getFace()), player)) {
            event.setCanceled(true);
        }
    }

    private static void explode(ExplosionEvent.Detonate event) {
        event.getAffectedBlocks().removeIf(pos -> blocked(event.getLevel(), pos, null));
    }

    private static void piston(PistonEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var resolver = event.getStructureHelper();
        if (resolver == null || !resolver.resolve()) return;
        var direction = event.getPistonMoveType() == PistonEvent.PistonMoveType.EXTEND
            ? event.getDirection() : event.getDirection().getOpposite();
        var data = Territories.get(level);
        String dimension = dimension(level);
        String owner = data.owner(dimension, ChunkPos.pack(event.getPos()));
        boolean crosses = java.util.stream.Stream.concat(resolver.getToDestroy().stream(),
                resolver.getToPush().stream().flatMap(pos -> java.util.stream.Stream.of(pos, pos.relative(direction))))
            .anyMatch(pos -> {
                String target = data.owner(dimension, ChunkPos.pack(pos));
                return target != null && !target.equals(owner);
            });
        if (crosses) event.setCanceled(true);
    }
}
