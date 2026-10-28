package com.reality.neoforge.client.resource;

import com.reality.common.resource.manifest.ResourceManifestCompletion;
import com.reality.common.resource.manifest.ResourceReloadWatchdog;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.resource.ResourceId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.render.item.ClientBlueprintView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.server.packs.*;
import net.minecraft.server.packs.repository.*;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import java.util.*;
import java.util.concurrent.*;

/** Coalesced, off-thread preparation; one native atlas/model reload per changed referenced set.
 * No files, decoding or model creation on the render path. Removed/session-old assets fail closed.
 */
public final class ClientPublishedItemAssets {
    private record Prepared(long session,Set<VisualAssetReference> refs,PublishedItemAssetPack pack){}
    private record Attempt(long epoch,long session,Set<VisualAssetReference> required){}
    private record Installation(Attempt attempt,Prepared prepared){}
    private record Preparation(Prepared prepared,Set<VisualAssetReference> unreadable){}
    private static final ExecutorService WORKER=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"Reality item asset preparation");t.setDaemon(true);return t;});
    private static Set<VisualAssetReference> desired=Set.of(),attempted=Set.of();
    private static Set<VisualAssetReference> templates=Set.of();
    private static final Map<UUID,VisualAssetReference> entityModels=new LinkedHashMap<>();
    private static Set<VisualAssetReference> peekModels=Set.of();
    private static final Map<net.minecraft.core.BlockPos,Set<VisualAssetReference>> blockDefinitions=new HashMap<>();
    private static final Map<VisualAssetReference,Integer> blockReferences=new HashMap<>();
    private static volatile Set<VisualAssetReference> eligible=Set.of();
    private static volatile Prepared offered;
    private static volatile Prepared baking;
    private static volatile Map<PublishedAssetResidency.Key,BakedModel> ready=Map.of();
    private static ResourceManifestCompletion.Snapshot manifest;
    private static com.reality.core.resource.ResourceManifest activeManifest;
    private static boolean initialized,dirty,preparing,atlasPopulated;
    private static final ResourceReloadWatchdog reloadWatchdog=new ResourceReloadWatchdog();
    private static final PublishedAssetRetry retry=new PublishedAssetRetry();
    private static Attempt reloading;
    private static Installation pendingInstall;
    private static long epoch,session,reloads,preparations,bakeRevision;
    private static long lastChange;
    private ClientPublishedItemAssets(){}

    public static void initialize(){
        if(initialized)return;initialized=true;
        NeoForgeClientResourceManager.getInstance().registerActiveManifestListener(next->{
            activeManifest=next;
            var previous=eligible;changed();
            if(!eligible.containsAll(previous)){
                // Deletion revokes use immediately, even while unrelated new files are
                // downloading. New files remain ineligible until their batch settles.
                ClientBlueprintView.clear();
                com.reality.neoforge.client.render.block.ClientBlueprintBlocks.assetsUnavailable();
                com.reality.neoforge.client.peek.PeekRenderer.invalidate();
            }
        });
        NeoForgeClientResourceManager.getInstance().registerManifestListener(snapshot->{
            manifest=snapshot;changed();
        });
    }
    public static void definitionsChanged(Collection<ItemBlueprint> definitions){
        var refs=new LinkedHashSet<VisualAssetReference>();
        for(var item:definitions){
            if(item.canvas()!=null)item.canvas().nodes().forEach(n->{if(n.visualAsset()!=null)refs.add(n.visualAsset());refs.addAll(n.capabilities().visualAssets());});
            if(item.ground()!=null)item.ground().nodes().forEach(n->{if(n.visualAsset()!=null)refs.add(n.visualAsset());refs.addAll(n.capabilities().visualAssets());});
            item.placements().values().forEach(block->collect(block,refs));
        }
        templates=Set.copyOf(refs);referencesChanged();
    }
    private static void collect(BlockBlueprint definition,Set<VisualAssetReference> refs){
        if(definition!=null)definition.canvas().nodes().forEach(n->{if(n.visualAsset()!=null)refs.add(n.visualAsset());refs.addAll(n.capabilities().visualAssets());});
    }
    /** Loaded per-instance overrides are not part of the shared template catalog. Track
     * references, not block values; identical packets and multiple copies do not reload. */
    public static void blockDefinitionChanged(net.minecraft.core.BlockPos position,BlockBlueprint definition){
        var collected=new LinkedHashSet<VisualAssetReference>();collect(definition,collected);
        var refs=Set.copyOf(collected);var previous=blockDefinitions.getOrDefault(position,Set.of());
        if(refs.equals(previous))return;
        if(refs.isEmpty())blockDefinitions.remove(position);else blockDefinitions.put(position.immutable(),refs);
        boolean changed=false;
        for(var ref:previous)if(!refs.contains(ref)){
            int count=blockReferences.get(ref);if(count==1){blockReferences.remove(ref);changed=true;}else blockReferences.put(ref,count-1);
        }
        for(var ref:refs)if(!previous.contains(ref)){
            int count=blockReferences.getOrDefault(ref,0);blockReferences.put(ref,count+1);if(count==0)changed=true;
        }
        if(changed)referencesChanged();
    }
    public static void clearBlocks(){blockDefinitions.clear();blockReferences.clear();referencesChanged();}
    public static void entityModel(UUID entity,VisualAssetReference ref){
        if(ref==null||!ref.model())entityModels.remove(entity);else entityModels.put(entity,ref);
        while(entityModels.size()>4096)entityModels.remove(entityModels.keySet().iterator().next());referencesChanged();
    }
    public static void clearEntityModels(){entityModels.clear();referencesChanged();}
    public static void peekModels(Collection<VisualAssetReference> refs){peekModels=refs.stream().filter(Objects::nonNull).filter(r->r.model()||r.kind("item")||r.kind("block")).collect(java.util.stream.Collectors.toUnmodifiableSet());referencesChanged();}
    public static void clearSession(){
        entityModels.clear();peekModels=Set.of();
        templates=Set.of();blockDefinitions.clear();blockReferences.clear();desired=Set.of();eligible=Set.of();
        manifest=null;activeManifest=null;offered=null;baking=null;ready=Map.of();attempted=null;pendingInstall=null;epoch++;session++;dirty=true;retry.reset();
        com.reality.neoforge.client.render.block.PublishedBlockTextures.clear();
    }
    private static void referencesChanged(){
        var refs=new LinkedHashSet<>(templates);refs.addAll(blockReferences.keySet());
        refs.addAll(entityModels.values());refs.addAll(peekModels);
        var next=Set.copyOf(refs);if(next.equals(desired))return;desired=next;changed();
    }
    private static void changed(){
        epoch++;dirty=true;lastChange=System.nanoTime();retry.reset();attempted=null;
        var next=new LinkedHashSet<VisualAssetReference>();
        if(manifest!=null)for(var ref:desired)if(authorised(ref))next.add(ref);
        eligible=Set.copyOf(next);
    }
    private static boolean authorised(VisualAssetReference ref){
        return PublishedAssetResidency.authorised(ref,activeManifest,manifest);
    }
    public static BakedModel model(VisualAssetReference ref){
        if(ref==null||!(VisualAssetReference.ITEM_TEXTURE.equals(ref.category())||ref.model())||!eligible.contains(ref))return null;
        return ready.get(PublishedAssetResidency.Key.of(ref));
    }
    public static net.minecraft.client.renderer.texture.TextureAtlasSprite blockSprite(VisualAssetReference ref){
        if(ref==null||!VisualAssetReference.BLOCK_TEXTURE.equals(ref.category())||!eligible.contains(ref))return null;
        var model=ready.get(PublishedAssetResidency.Key.of(ref));return model==null?null:model.getParticleIcon(net.neoforged.neoforge.client.model.data.ModelData.EMPTY);
    }
    public static long reloads(){return reloads;}
    public static long preparations(){return preparations;}
    public static boolean idle(){return !dirty&&!preparing&&pendingInstall==null&&!reloadWatchdog.pending()&&!retry.pending();}
    public static void tick(){
        var mc=Minecraft.getInstance();
        if(reloadWatchdog.pending()){
            var observation=reloadWatchdog.observe(System.nanoTime(),mc.getOverlay()!=null,bakeRevision);
            if(observation==ResourceReloadWatchdog.Observation.STALLED)
                RealityMod.LOGGER.warn("[Reality Assets] Native reload is still showing its loading overlay after 60 seconds; no overlapping reload started");
            if(observation==ResourceReloadWatchdog.Observation.FINISHED_AFTER_BAKE){
                RealityMod.LOGGER.warn("[Reality Assets] Native recovery finished baking without completing its original reload future");
                settleReload(reloading,null);
            }else if(observation==ResourceReloadWatchdog.Observation.ENDED_WITHOUT_BAKE){
                settleReload(reloading,new IllegalStateException("Native reload ended without a completed model bake"));
                RealityMod.LOGGER.error("[Reality Assets] Native reload ended without a completed model bake; vanilla fallback retained");
            }
        }
        if(pendingInstall!=null&&!reloadWatchdog.pending()&&mc.getOverlay()==null){
            var pending=pendingInstall;pendingInstall=null;
            if(pending.attempt().epoch()==epoch){install(pending,mc);return;}
            dirty=true;attempted=null;
        }
        if(retry.due(System.nanoTime())&&!preparing&&!reloadWatchdog.pending()&&mc.getOverlay()==null){
            retry.started();dirty=true;attempted=null;
        }
        if(!dirty||preparing||pendingInstall!=null||reloadWatchdog.pending()||manifest==null
                ||!manifest.manifest().equals(activeManifest)||System.nanoTime()-lastChange<200_000_000L||mc.getOverlay()!=null)return;
        var previous=offered;
        PublishedAssetResidency.Plan plan;
        try{plan=PublishedAssetResidency.plan(eligible,previous==null?Set.of():previous.refs(),ClientPublishedItemAssets::authorised);}
        catch(RuntimeException excessive){dirty=false;RealityMod.LOGGER.error("[Reality Assets] Referenced texture budget exceeded; existing pack retained",excessive);return;}
        var refs=plan.references();dirty=false;
        if(refs.isEmpty()&&!atlasPopulated){
            // Startup / texture-free worlds have no native atlas data to install or
            // remove. clearSession deliberately does not reset atlasPopulated: an old
            // nonempty pack must still be unloaded once, not mistaken for an empty one.
            offered=new Prepared(session,Set.of(),new PublishedItemAssetPack(Map.of()));
            attempted=refs;retry.reset();return;
        }
        if(previous!=null&&PublishedAssetResidency.canReuse(plan.keys(),previous.refs(),ready.keySet(),atlasPopulated)){
            // Addresses may change when the same image is published in another bundle.
            // Hash/type/dimensions identify baked content; keep current authorisation addresses.
            offered=new Prepared(session,refs,previous.pack());attempted=refs;retry.reset();return;
        }
        // An unrelated resource change, or unchanged repeated publication, never causes a reload.
        if(refs.equals(attempted))return;
        attempted=refs;var attempt=new Attempt(epoch,session,eligible);preparing=true;preparations++;
        var cache=NeoForgeClientResourceManager.getInstance().getCache();
        CompletableFuture.supplyAsync(()->{
            var unreadable=new LinkedHashSet<VisualAssetReference>();
            var textures=PublishedAssetPreparation.prepare(refs,attempt.required(),
                    ref->{
                        try{
                            var data=cache==null?Optional.<byte[]>empty():cache.getResource(ResourceId.parse(ref.resource()),ref.hash());
                            if(data.isEmpty())unreadable.add(ref);
                            return data;
                        }catch(RuntimeException failure){unreadable.add(ref);throw failure;}
                    },
                    (ref,reason)->RealityMod.LOGGER.warn("[Reality Assets] Texture {} unavailable: {}",ref.resource(),reason));
            return new Preparation(new Prepared(attempt.session(),Set.copyOf(textures.keySet()),new PublishedItemAssetPack(textures)),Set.copyOf(unreadable));
        },WORKER).whenComplete((result,error)->mc.execute(()->{
            preparing=false;
            if(attempt.epoch()!=epoch){dirty=true;attempted=null;return;}
            if(error!=null){attemptFailed(attempt);RealityMod.LOGGER.error("[Reality Assets] Failed preparing native item pack",error);return;}
            // Only actual cache read failures can request another download. Capacity or
            // unsupported PNG failures are not fixed by downloading identical bytes.
            for(var ref:result.unreadable())NeoForgeClientResourceManager.getInstance()
                    .reportUnavailable(ResourceId.parse(ref.resource()),ref.hash(),cache);
            // A manual reload may have started while the worker was reading files. The
            // next tick installs only after that native overlay/reload has finished.
            pendingInstall=new Installation(attempt,result.prepared());
        }));
    }
    private static void install(Installation installation,Minecraft mc){
        var attempt=installation.attempt();var prepared=installation.prepared();
        var old=offered;offered=prepared;
        if(prepared.refs().isEmpty()&&!atlasPopulated){settleAttempt(attempt);return;}
        // Missing/corrupt files should not repeatedly rebuild an identical partial atlas.
        var preparedKeys=PublishedAssetResidency.keys(prepared.refs());
        if(old!=null&&PublishedAssetResidency.canReuse(preparedKeys,old.refs(),ready.keySet(),atlasPopulated)){
            settleAttempt(attempt);return;
        }
        if(!prepared.refs().isEmpty())atlasPopulated=true;
        reloading=attempt;long reloadToken=reloadWatchdog.begin(System.nanoTime(),bakeRevision);reloads++;
        try{
            mc.reloadResourcePacks().whenComplete((ignored,failure)->mc.execute(()->finishReload(reloadToken,attempt,failure)));
        }catch(RuntimeException failure){finishReload(reloadToken,attempt,failure);}
    }
    private static void finishReload(long token,Attempt attempt,Throwable failure){
        if(!reloadWatchdog.complete(token))return;
        settleReload(attempt,failure);
    }
    private static void settleReload(Attempt attempt,Throwable failure){
        reloading=null;
        // A late old connection may release the native reload barrier, but cannot clear
        // the new connection's models or consume its recovery budget.
        if(attempt==null||attempt.session()!=session)return;
        if(failure!=null){
            failedBake();attemptFailed(attempt);
            RealityMod.LOGGER.error("[Reality Assets] Native item pack reload failed",failure);
        }else settleAttempt(attempt);
        ClientBlueprintView.clear();
    }
    private static void settleAttempt(Attempt attempt){
        if(attempt.session()!=session)return;
        if(attempt.epoch()!=epoch){dirty=true;attempted=null;return;}
        if(ready.keySet().containsAll(PublishedAssetResidency.keys(attempt.required())))retry.reset();
        else attemptFailed(attempt);
    }
    private static void attemptFailed(Attempt attempt){
        if(attempt.session()!=session)return;
        if(attempt.epoch()!=epoch){dirty=true;attempted=null;return;}
        if(!retry.failed(System.nanoTime()))RealityMod.LOGGER.warn(
                "[Reality Assets] Recovery limit reached; vanilla fallback retained. F3+T or a new manifest/publication can retry.");
    }
    private static void failedBake(){
        ready=Map.of();ClientBlueprintView.clear();
        com.reality.neoforge.client.render.block.PublishedBlockTextures.clear();
        com.reality.neoforge.client.render.block.ClientBlueprintBlocks.assetsUnavailable();
        com.reality.neoforge.client.peek.PeekRenderer.invalidate();
    }
    public static void addPack(AddPackFindersEvent event){
        if(event.getPackType()!=PackType.CLIENT_RESOURCES)return;
        event.addRepositorySource(consumer->{
            var snapshot=offered;
            var pack=snapshot==null?new PublishedItemAssetPack(Map.of()):snapshot.pack();
            var supplier=new Pack.ResourcesSupplier(){
                @Override public PackResources openPrimary(PackLocationInfo location){return pack;}
                @Override public PackResources openFull(PackLocationInfo location,Pack.Metadata metadata){baking=snapshot;return pack;}
            };
            var entry=Pack.readMetaAndCreate(PublishedItemAssetPack.LOCATION,supplier,PackType.CLIENT_RESOURCES,new PackSelectionConfig(true,Pack.Position.TOP,true));
            if(entry!=null)consumer.accept(entry.hidden());
        });
    }
    public static void registerModels(ModelEvent.RegisterAdditional event){var snapshot=baking;if(snapshot!=null&&snapshot.session()==session)snapshot.refs().forEach(ref->{
        event.register(PublishedItemAssetPack.model(ref));var mesh=snapshot.pack().mesh(ref);
        if(mesh!=null)for(int i=0;i<mesh.materials().size();i++)event.register(PublishedItemAssetPack.material(ref,i));
    });}
    public static void baked(ModelEvent.BakingCompleted event){
        com.reality.neoforge.client.render.block.PublishedBlockTextures.clear();
        bakeRevision++;
        var snapshot=baking;var result=new HashMap<PublishedAssetResidency.Key,BakedModel>();
        atlasPopulated=snapshot!=null&&!snapshot.refs().isEmpty();
        if(snapshot!=null&&snapshot.session()==session)for(var ref:snapshot.refs()){
            var model=event.getModels().get(PublishedItemAssetPack.model(ref));
            var mesh=snapshot.pack().mesh(ref);
            if(mesh!=null&&model!=null&&model!=event.getModelManager().getMissingModel()){
                boolean complete=true;for(int i=0;i<mesh.materials().size();i++){var material=event.getModels().get(PublishedItemAssetPack.material(ref,i));if(material==null||material==event.getModelManager().getMissingModel())complete=false;}
                if(!complete)continue;
                model=new PublishedMeshBakedModel(model,mesh,index->event.getModels().get(PublishedItemAssetPack.material(ref,index)).getParticleIcon());
            }
            if(model!=null&&model!=event.getModelManager().getMissingModel())result.put(PublishedAssetResidency.Key.of(ref),model);
        }
        ready=Map.copyOf(result);
        ClientBlueprintView.clear();
        if(!reloadWatchdog.pending()){
            // Native/manual resource reload is an explicit recovery opportunity. Our own
            // automatic reloads must not reset their retry budget or start download loops.
            retry.reset();attempted=null;dirty=true;lastChange=System.nanoTime();
            NeoForgeClientResourceManager.getInstance().retryFallbacks();
            ClientPublishedEntityTextures.resourcesReloaded();
        }
        // All atlas coordinates changed even if the logical asset references stayed equal.
        // Vanilla reload rebuilds terrain; also discard the independent peek mesh cache.
        Minecraft.getInstance().execute(()->com.reality.neoforge.client.peek.PeekRenderer.invalidate());
    }
}
