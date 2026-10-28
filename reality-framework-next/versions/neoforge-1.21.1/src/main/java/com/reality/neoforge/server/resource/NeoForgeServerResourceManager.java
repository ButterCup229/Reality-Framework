package com.reality.neoforge.server.resource;

import com.reality.common.resource.manifest.ServerResourceManager;
import com.reality.common.resource.transfer.ResourceChunk;
import com.reality.common.resource.transfer.TransferScheduler;
import com.reality.core.resource.ResourceDescriptor;
import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourceManifest;
import com.reality.core.resource.ResourceTransferPolicy;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.resource.ClientboundResourceChunkPayload;
import com.reality.neoforge.network.resource.ClientboundResourceManifestPayload;
import com.reality.neoforge.network.resource.ServerboundRequestResourcePayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Server-side resource manager coordinating scanning, manifest distribution,
 * and throttled chunk streaming to clients.
 */
public class NeoForgeServerResourceManager {

    private static final NeoForgeServerResourceManager INSTANCE = new NeoForgeServerResourceManager();

    private ServerResourceManager resourceManager;
    private TransferScheduler transferScheduler;
    private ResourceManifest currentManifest = ResourceManifest.empty();
    private final java.util.Map<java.util.UUID,Long> manifestRetries=new java.util.HashMap<>();

    private NeoForgeServerResourceManager() {}

    public static NeoForgeServerResourceManager getInstance() {
        return INSTANCE;
    }

    public synchronized void initialize(Path assetsDir) {
        manifestRetries.clear();
        this.resourceManager = new ServerResourceManager(assetsDir, ResourceTransferPolicy.DEFAULT);
        this.transferScheduler = new TransferScheduler(ResourceTransferPolicy.DEFAULT);

        try {
            this.currentManifest = resourceManager.buildManifest();
            RealityMod.LOGGER.info("[Reality Resource] Initialized server assets at {}, found {} resources",
                    assetsDir, currentManifest.size());
        } catch (IOException e) {
            RealityMod.LOGGER.error("[Reality Resource] Failed to build resource manifest: {}", e.getMessage());
            this.currentManifest = ResourceManifest.empty();
        }
    }

    public synchronized boolean reload() {
        if (resourceManager != null) {
            try {
                resourceManager.incrementVersion();
                this.currentManifest = resourceManager.buildManifest();
                this.transferScheduler = new TransferScheduler(ResourceTransferPolicy.DEFAULT);
                RealityMod.LOGGER.info("[Reality Resource] Reloaded server assets, new version v{}, {} resources",
                        currentManifest.version(), currentManifest.size());
                return true;
            } catch (IOException e) {
                RealityMod.LOGGER.error("[Reality Resource] Failed to reload resource manifest: {}", e.getMessage());
            }
        }
        return false;
    }

    /** Server thread publication barrier: do not expose a blueprint if manifest limits omitted its assets. */
    public synchronized void ensurePublished(MinecraftServer server,java.util.Collection<com.reality.core.creator.appearance.VisualAssetReference> references) throws IOException {
        if(references.isEmpty())return;
        if(resourceManager==null||transferScheduler==null)throw new IOException("世界素材服务未就绪");
        if(references.stream().allMatch(ref->currentManifest.find(ResourceId.parse(ref.resource())).filter(d->d.hash().equals(ref.hash())).isPresent()))return;
        resourceManager.incrementVersion();
        var candidate=resourceManager.buildManifest();
        for(var ref:references){
            var descriptor=candidate.find(ResourceId.parse(ref.resource())).orElseThrow(()->new IOException("素材超出世界分发容量或文件缺失："+ref.resource()));
            if(!descriptor.hash().equals(ref.hash()))throw new IOException("素材校验不符："+ref.resource());
        }
        currentManifest=candidate;
        transferScheduler=new TransferScheduler(ResourceTransferPolicy.DEFAULT);
        for(var player:server.getPlayerList().getPlayers())onPlayerJoin(player);
    }

    public synchronized void ensureMediaPublished(MinecraftServer server,java.util.Map<ResourceId,String> refs)throws IOException {
        if(refs.isEmpty())return;if(resourceManager==null)throw new IOException("世界素材服务未就绪");
        if(refs.entrySet().stream().allMatch(e->currentManifest.find(e.getKey()).filter(d->d.hash().equals(e.getValue())).isPresent()))return;
        resourceManager.incrementVersion();var candidate=resourceManager.buildManifest();
        for(var e:refs.entrySet())if(candidate.find(e.getKey()).filter(d->d.hash().equals(e.getValue())).isEmpty())throw new IOException("媒体超过世界分发容量或缺失："+e.getKey());
        currentManifest=candidate;transferScheduler=new TransferScheduler(ResourceTransferPolicy.DEFAULT);for(var p:server.getPlayerList().getPlayers())onPlayerJoin(p);
    }
    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            onPlayerJoin(player);
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            onPlayerDisconnect(player);
        }
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        tick(event.getServer());
    }

    public void onPlayerJoin(ServerPlayer player) {
        if (currentManifest == null) return;

        RealityMod.LOGGER.info("[Reality Resource] Sending manifest v{} to joining player {}",
                currentManifest.version(), player.getScoreboardName());
        sendManifest(player);

        // Integrated hosts use the same bounded, hash-checked transfer path as remote clients.
    }

    private void sendManifest(ServerPlayer player){
        try{
            PacketDistributor.sendToPlayer(player,new ClientboundResourceManifestPayload(currentManifest.version(),List.copyOf(currentManifest.descriptors().values())));
            manifestRetries.remove(player.getUUID());
        }catch(RuntimeException error){
            // One closing connection must not prevent other observers receiving the new pack.
            // Retry this exact online player at a bounded cadence, using the newest manifest.
            if(!manifestRetries.containsKey(player.getUUID()))RealityMod.LOGGER.warn("[Reality Resource] Could not queue manifest for {}; will retry while connected",player.getScoreboardName(),error);
            manifestRetries.put(player.getUUID(),System.nanoTime()+5_000_000_000L);
        }
    }

    public void handleResourceRequests(ServerPlayer player, List<ServerboundRequestResourcePayload.RequestItem> requests) {
        if (resourceManager == null || transferScheduler == null) return;

        for (var req : requests) {
            Optional<ResourceDescriptor> descOpt = currentManifest.find(req.id());
            if (descOpt.isEmpty()) {
                RealityMod.LOGGER.warn("[Reality Resource] Player {} requested non-existent resource: {}",
                        player.getScoreboardName(), req.id());
                continue;
            }

            try {
                if (transferScheduler.hasTransfer(player.getUUID(),req.id(),descOpt.get().hash())) continue;
                if (transferScheduler.getActiveCount(player.getUUID()) + transferScheduler.getPendingCount(player.getUUID()) >= 16) break;
                Optional<byte[]> dataOpt = resourceManager.getResourceBytes(req.id());
                if (dataOpt.isPresent()) {
                    if (!ServerResourceManager.computeSha256(dataOpt.get()).equalsIgnoreCase(descOpt.get().hash())) continue;
                    transferScheduler.enqueue(player.getUUID(), new TransferScheduler.TransferRequest(
                            req.id(),
                            descOpt.get().hash(),
                            dataOpt.get(),
                            req.priority(),
                            System.currentTimeMillis()
                    ));
                }
            } catch (IOException | IllegalArgumentException e) {
                RealityMod.LOGGER.error("[Reality Resource] Error reading resource {} for player {}: {}",
                        req.id(), player.getScoreboardName(), e.getMessage());
            }
        }
    }

    public void handleChunkAck(ServerPlayer player, ResourceId resourceId, String hash, int chunkIndex) {
        if (transferScheduler != null) {
            transferScheduler.acknowledgeChunk(player.getUUID(), resourceId, hash, chunkIndex);
        }
    }

    public void onPlayerDisconnect(ServerPlayer player) {
        manifestRetries.remove(player.getUUID());
        if (transferScheduler != null) {
            transferScheduler.onClientDisconnect(player.getUUID());
        }
    }

    public void tick(MinecraftServer server) {
        if (transferScheduler == null || server == null) return;
        if(!manifestRetries.isEmpty())for(var entry:java.util.Map.copyOf(manifestRetries).entrySet()){
            var player=server.getPlayerList().getPlayer(entry.getKey());
            if(player==null)manifestRetries.remove(entry.getKey());
            else if(System.nanoTime()>=entry.getValue())sendManifest(player);
        }

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Optional<ResourceChunk> nextChunk = transferScheduler.pollNextChunk(player.getUUID());
            if (nextChunk.isPresent()) {
                ResourceChunk chunk = nextChunk.get();
                PacketDistributor.sendToPlayer(player, new ClientboundResourceChunkPayload(
                        chunk.resourceId(),
                        chunk.expectedHash(),
                        chunk.chunkIndex(),
                        chunk.totalChunks(),
                        chunk.data()
                ));
            }
        }
    }

    public ResourceManifest getCurrentManifest() {
        return currentManifest;
    }
}
