package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.systems.RenderSystem;
import com.reality.neoforge.compat.sodium.SodiumPeekBackend;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import java.util.*;

/** Incremental, independent section cache. Reads only chunks already loaded by the game. */
final class PeekTerrain implements AutoCloseable {
    private static final boolean SODIUM=net.neoforged.fml.ModList.get().isLoaded("sodium");
    private final LinkedHashMap<BlockPos, PeekMesh> cache=new LinkedHashMap<>(128,.75f,true);
    private volatile boolean resident;
    boolean hasCachedSections(){return resident;}
    private final Set<BlockPos> dirty=new HashSet<>();
    private final PeekRegionUpdates<BlockPos,PeekRegion> regions=new PeekRegionUpdates<>();
    private final Map<BlockPos,LinkedHashMap<BlockPos,PeekMesh>> regionMeshes=new HashMap<>();
    private final Map<BlockPos,Long> deferredCosts=new HashMap<>();
    private final Map<BlockPos,Long> costs=new LinkedHashMap<>();
    private final PeekCacheRecency<BlockPos> recency=new PeekCacheRecency<>();
    private final Set<BlockPos> selectedSet=new HashSet<>();
    private final Map<BlockPos,Integer> residentOrder=new HashMap<>();
    private long refusedBuilds, warmBuilds, budgetEvictions;
    private boolean preparing;
    private boolean preferRegionUpload;
    private List<BlockPos> selectedRegions=List.of();
    private Set<BlockPos> selectedRegionSet=Set.of();
    private int drawCalls;
    private long selectionRevision;
    private long residentRevision=-1,regionBuilds;
    private double regionMillis;
    private final Map<BlockPos,Integer> visibleOrder=new HashMap<>();
    private final ArrayDeque<BlockPos> pending=new ArrayDeque<>();
    private List<BlockPos> selected=List.of();
    private PeekSceneSnapshot snapshot;
    private PeekSectionPresence positionSections=new PeekSectionPresence(List.of());
    private long nextSelection, nextMotionSelection, nextAppearance, bytes, builtSections;
    private double buildMillis,selectionMillis,maxSelectionMillis;
    private final Matrix4f lastView=new Matrix4f(), lastProjection=new Matrix4f();
    private Frustum currentFrustum;
    private Vec3 lastCamera=Vec3.ZERO;
    private int lastDistance;
    private PeekViewVolume.PixelRect lastAperture;
    private com.mojang.blaze3d.vertex.VertexFormat meshFormat;
    private Object materialKey;
    private SodiumPeekBackend nativeTerrain;
    private boolean nativeFailed;
    private long nativeFallbacks;
    void dirty(int x, int y, int z) {
        if (!RenderSystem.isOnRenderThread()) { RenderSystem.recordRenderCall(() -> dirty(x,y,z)); return; }
        var pos=new BlockPos(x*16,y*16,z*16);
        if(nativeTerrain!=null && nativeTerrain.pending(pos)){nativeTerrain.invalidate(pos);dirty.add(pos);}
        deferredCosts.remove(pos); // Edited geometry may now fit; the old rejected-size estimate is stale.
        if (cache.containsKey(pos)) dirty.add(pos);
        // A formerly empty, uncached slice can gain visible blocks during a building switch.
        // Wake selection once, only inside the existing view; never poll/rebuild distant terrain.
        else if(nextSelection!=0&&currentFrustum!=null&&box(pos).distanceToSqr(lastCamera)<=(double)lastDistance*lastDistance
                &&currentFrustum.isVisible(box(pos)))nextSelection=0;
        // Chunk lighting can emit many notifications. Coalesce them until the next selection interval.
    }
    void update(RenderLevelStageEvent event, Matrix4f projection) {
        update(event.getModelViewMatrix(),projection,event.getCamera().getPosition(),false);
    }
    void warm(Matrix4f view,Matrix4f projection,Vec3 eye){update(view,projection,eye,true);}
    private void update(Matrix4f view,Matrix4f projection,Vec3 eye,boolean warm) {
        long now=System.nanoTime();
        // A resource/view-distance reload can replace Sodium's builder AFTER shader reload.
        // This is a new owner/session, not a backend fault; discard old tasks and reconnect.
        if(nativeTerrain!=null&&!nativeTerrain.currentWorld()){clearMeshes();snapshot=null;nextSelection=0;}
        var format=PeekIrisPipeline.format();var materials=PeekIrisPipeline.materialKey();
        if(meshFormat!=format||materialKey!=materials){clearMeshes();meshFormat=format;materialKey=materials;nextSelection=0;}
        if (snapshot==null || now>=nextAppearance) {
            var current=PeekSceneSnapshot.capture();
            if (!current.equals(snapshot)) {
                if(nativeTerrain!=null)nativeTerrain.invalidateAll();
                if(snapshot==null)clearMeshes();
                else {
                    deferredCosts.clear();
                    // Retain identical cached geometry across observer/scene changes. A changed
                    // type or object only invalidates meshes whose sampled halo depends on it.
                    var types=PeekAppearanceChanges.changedKeys(snapshot.types(),current.types());
                    var bounds=PeekAppearanceChanges.changedObjects(snapshot.objects(),current.objects());
                    if(!types.isEmpty()||!bounds.isEmpty())for(var entry:cache.entrySet()){
                        var p=entry.getKey();
                        if(entry.getValue().dependsOn(types)||entry.getValue().nativeTerrain&&!bounds.isEmpty()
                                ||bounds.stream().anyMatch(b->PeekAppearanceChanges.touchesHalo(p.getX(),p.getY(),p.getZ(),b)))dirty.add(p);
                    }
                    // Server batches affect only their sections, not the whole warmed terrain cache.
                    int halo=nativeTerrain==null?1:2;
                    for(var p:current.changedPositions(snapshot))
                        for(int x=(p.getX()-halo)>>4;x<=(p.getX()+halo)>>4;x++)
                            for(int y=(p.getY()-halo)>>4;y<=(p.getY()+halo)>>4;y++)
                                for(int z=(p.getZ()-halo)>>4;z<=(p.getZ()+halo)>>4;z++)dirty(x,y,z);
                }
                snapshot=current;positionSections=new PeekSectionPresence(current.positions().keySet());nextSelection=0;
            }
            nextAppearance=now+100_000_000L;
        }
        int distance=PeekSession.renderDistance();
        boolean changed=!Objects.equals(lastAperture,PeekRenderer.timepieceRect)
                || eye.distanceToSqr(lastCamera)>.01 || distance!=lastDistance
                || !lastView.equals(view,.001f) || !lastProjection.equals(projection,.001f);
        if (preparing!=warm || now>=nextSelection || now>=nextMotionSelection && (changed || !dirty.isEmpty())) {
            preparing=warm;long selectionStart=System.nanoTime();select(view,projection,eye,distance,warm);
            selectionMillis=(System.nanoTime()-selectionStart)/1_000_000d;maxSelectionMillis=Math.max(maxSelectionMillis,selectionMillis);
            lastCamera=eye; lastDistance=distance; nextSelection=now+1_000_000_000L;
            lastView.set(view); lastProjection.set(projection);
            lastAperture=PeekRenderer.timepieceRect;
            nextMotionSelection=now+(warm?500_000_000L:100_000_000L);
        }
        if(nativeTerrain==null&&!nativeFailed&&SodiumPeekBackend.enabled()) {
            try{nativeTerrain=new SodiumPeekBackend();}
            catch(RuntimeException failure){disableNative(failure);}
        }
        // No periodic full rebuild. Actual block/light notifications and appearance changes invalidate meshes.
        // Compile at most one indivisible section per frame; avoid bursts on the render thread.
        long byteLimit=warm?PeekWarmup.MAX_BYTES:PeekWarmup.VIEW_MAX_BYTES;
        int sectionLimit=warm?PeekWarmup.MAX_SECTIONS:PeekWarmup.VIEW_MAX_SECTIONS;
        // Speculative preparation must never evict previously viewed geometry.
        Set<BlockPos> protectedSections=warm?cache.keySet():selectedSet;
        // One completed section per visit. Snapshot validation precedes polling/upload.
        if(preferRegionUpload && uploadRegion()){
            preferRegionUpload=false;
            updateResidentOrder();
            return;
        }
        if(nativeTerrain!=null) {
            int waiting=nativeTerrain.pendingCount();
            var result=nativeTerrain.poll();
            if(nativeTerrain.pendingCount()!=waiting)nextSelection=0;
            if(result!=null)try {
                if(result.failure()!=null)throw new IllegalStateException("Native peek build failed",result.failure());
                if(selectedSet.contains(result.origin())&&Minecraft.getInstance().level.hasChunkAt(result.origin())) {
                    install(new PeekMesh(result.origin(),result.sources(),result.bytes()),warm,result);
                }else if(!cache.containsKey(result.origin()))nativeTerrain.remove(result.origin());
            }catch(RuntimeException failure){disableNative(failure);}
            finally{SodiumPeekBackend.release(result);}
            if(nativeTerrain!=null&&nativeTerrain.pendingCount()!=waiting)nativeTerrain.discardUncached(cache.keySet());
        }
        for(int built=0; built<1 && !pending.isEmpty();) {
            var pos=pending.removeFirst();
            if (!Minecraft.getInstance().level.hasChunkAt(pos)) continue;
            if(nativeTerrain!=null&&nativeTerrain.pending(pos))continue;
            if(warm && (bytes>=byteLimit || !cache.containsKey(pos)&&cache.size()>=sectionLimit))break;
            var known=deferredCosts.get(pos);
            if(known!=null&&!PeekCacheAdmission.plan(costs,protectedSections,pos,known,byteLimit,sectionLimit,recency.priorities()).accepted())continue;
            var old=cache.get(pos);
            if (old!=null && !dirty.remove(pos)) continue;
            built++;
            long start=System.nanoTime();
            if(nativeTerrain!=null) {
                if(!nativeTerrain.available()){pending.addFirst(pos);if(old!=null)dirty.add(pos);break;}
                var captured=PeekSodiumCapture.capture(pos,snapshot,nativeTerrain.emptyModelData());
                if(captured!=null) {
                    if(nativeTerrain.submit(captured.section(),captured.sources(),eye)) {
                        if(warm)warmBuilds++;buildMillis=(System.nanoTime()-start)/1_000_000d;continue;
                    }
                    pending.addFirst(pos);if(old!=null)dirty.add(pos);break;
                }
                nativeFallbacks++;
            }
            var replacement=new PeekMesh(pos,snapshot);
            builtSections++;if(warm)warmBuilds++; buildMillis=(System.nanoTime()-start)/1_000_000d;
            install(replacement,warm,null);
        }
        updateResidentOrder();
        preferRegionUpload=regions.pending()>0;
    }
    private void updateResidentOrder(){
        if(residentRevision!=selectionRevision){
            residentOrder.clear();
            for(var entry:visibleOrder.entrySet()){
                var mesh=cache.get(entry.getKey());
                if(mesh!=null&&!mesh.nativeTerrain)residentOrder.put(entry.getKey(),entry.getValue());
            }
            residentRevision=selectionRevision;
        }
    }
    private boolean uploadRegion(){
        // Atomically replace one batch; other dirty visible batches remain drawable meanwhile.
        // A burst of arriving sections uploads a region at most once per 50 ms. No full-cache scan.
        return regions.updateOne(selectedRegionSet,System.nanoTime(),50_000_000L,origin -> {
            long start=System.nanoTime();var members=regionMeshes.get(origin);
            var result=new PeekRegion(origin,members==null?List.of():List.copyOf(members.values()));
            regionBuilds++;regionMillis=(System.nanoTime()-start)/1_000_000d;return result;
        });
    }
    private void install(PeekMesh replacement,boolean warm,SodiumPeekBackend.Completed nativeResult) {
        var pos=replacement.origin;var old=cache.get(pos);
        var admission=PeekCacheAdmission.plan(costs,warm?cache.keySet():selectedSet,pos,replacement.bytes,
                warm?PeekWarmup.MAX_BYTES:PeekWarmup.VIEW_MAX_BYTES,warm?PeekWarmup.MAX_SECTIONS:PeekWarmup.VIEW_MAX_SECTIONS,recency.priorities());
        if(!admission.accepted()){
            deferredCosts.put(pos,replacement.bytes);refusedBuilds++;replacement.close();if(old!=null)dirty.add(pos);
            else if(nativeResult!=null)nativeTerrain.remove(pos);
            return;
        }
        for(var victim:admission.evictions()){removeMesh(victim);budgetEvictions++;}
        if(nativeResult!=null){nativeTerrain.upload(nativeResult);builtSections++;}
        else if(old!=null&&old.nativeTerrain&&nativeTerrain!=null)nativeTerrain.remove(pos);
        deferredCosts.remove(pos);dirty.remove(pos);
        if(old!=null){bytes-=old.bytes;old.close();}
        cache.put(pos,replacement);resident=true;costs.put(pos,replacement.bytes);bytes+=replacement.bytes;
        var members=regionMeshes.computeIfAbsent(PeekRegion.origin(pos),key->new LinkedHashMap<>());
        if(replacement.nativeTerrain)members.remove(pos);else members.put(pos,replacement);
        if(members.isEmpty())regionMeshes.remove(PeekRegion.origin(pos));
        if(!warm)recency.viewed(pos);
        // Native meshes already live in Sodium's regions. Do not upload empty legacy
        // batches on every native completion; still replace mixed/fallback regions.
        if(!replacement.nativeTerrain || old!=null&&!old.nativeTerrain) {
            if(members.isEmpty())regions.remove(PeekRegion.origin(pos));
            else regions.mark(PeekRegion.origin(pos));
        }
        selectionRevision++;
    }
    private void disableNative(RuntimeException failure) {
        nativeFailed=true;
        if(nativeTerrain!=null){try{nativeTerrain.close();}catch(RuntimeException cleanup){failure.addSuppressed(cleanup);}nativeTerrain=null;}
        cache.entrySet().stream().filter(e->e.getValue().nativeTerrain).map(Map.Entry::getKey).toList().forEach(this::removeMesh);
        nextSelection=0;
        com.reality.neoforge.RealityMod.LOGGER.warn("Optional Sodium peek backend stopped; retaining legacy preview",failure);
    }
    private void removeMesh(BlockPos pos){
        var mesh=cache.remove(pos);if(mesh==null)return;resident=!cache.isEmpty();
        if(nativeTerrain!=null)nativeTerrain.remove(pos);
        bytes-=mesh.bytes;mesh.close();costs.remove(pos);recency.remove(pos);dirty.remove(pos);
        selectionRevision++;
        // Hidden batches can be freed immediately; visible batches swap only once replacement is ready.
        var key=PeekRegion.origin(pos);
        var members=regionMeshes.get(key);
        if(members!=null){members.remove(pos);if(members.isEmpty())regionMeshes.remove(key);}
        if(members==null||members.isEmpty()||!selectedRegionSet.contains(key))regions.remove(key);
        else if(!mesh.nativeTerrain)regions.mark(key);
    }

    void reselect(){nextSelection=0;}
    private void select(Matrix4f view, Matrix4f projection, Vec3 eye, int distance,boolean warm) {
        var mc=Minecraft.getInstance();
        var level=mc.level;
        Matrix4f cropped;
        if (PeekSession.timepiece||PeekRenderer.modelSurface()) {
            var main=mc.getMainRenderTarget();
            cropped=TimepieceAperture.crop(projection,PeekRenderer.timepieceRect,main.width,main.height);
        }
        else if (PeekSession.hand) cropped=PeekViewVolume.crop(projection,-.4f,-.4f,.4f,.4f);
        else {
            var center=PeekSession.center.subtract(eye);
            var right=PeekSession.right.scale(PeekSession.halfWindow()); var up=new Vec3(0,PeekSession.halfWindow(),0);
            cropped=PeekViewVolume.aperture(projection,view,new Vector4f[]{
                    point(center.subtract(right).subtract(up)),point(center.add(right).subtract(up)),
                    point(center.add(right).add(up)),point(center.subtract(right).add(up))});
        }
        var frustum=new Frustum(view,cropped);
        frustum.prepare(eye.x,eye.y,eye.z);
        currentFrustum=frustum;
        var candidates=new ArrayList<BlockPos>();
        var lensSections=PeekBuildingCache.enabled()&&!warm?new ArrayList<BlockPos>():null;
        int cx=SectionPos.blockToSectionCoord(eye.x), cz=SectionPos.blockToSectionCoord(eye.z);
        int chunks=(distance+15)/16;
        boolean replacesAir=snapshot.types().containsKey(ResourceLocation.withDefaultNamespace("air"));
        for (int x=cx-chunks;x<=cx+chunks;x++) for (int z=cz-chunks;z<=cz+chunks;z++) {
            var chunkBounds=new AABB(x*16,level.getMinBuildHeight(),z*16,x*16+16,level.getMaxBuildHeight(),z*16+16);
            if (!frustum.isVisible(chunkBounds)&&!(!warm&&PeekIrisPipeline.shadowVisible(chunkBounds))) continue;
            var chunk=level.getChunkSource().getChunk(x,z,ChunkStatus.FULL,false);
            if (chunk==null) continue; // Never asks the server to load or generate a chunk.
            var sections=chunk.getSections();
            for (int i=0;i<sections.length;i++) {
                int y=level.getSectionYFromSectionIndex(i)*16;
                var pos=new BlockPos(x*16,y,z*16);
                var bounds=box(pos);
                if (bounds.distanceToSqr(eye)> (double)distance*distance || !frustum.isVisible(bounds)&&!(!warm&&PeekIrisPipeline.shadowVisible(bounds))) continue;
                if(lensSections!=null)lensSections.add(pos);
                if(sections[i].hasOnlyAir() && snapshot.objects().stream().noneMatch(o -> {
                    var b=o.getWorldBounds();
                    return b.maxX()>bounds.minX && b.minX()<bounds.maxX && b.maxY()>bounds.minY
                            && b.minY()<bounds.maxY && b.maxZ()>bounds.minZ && b.minZ()<bounds.maxZ;
                }) && !positionSections.contains(pos) && !PeekBuildingCache.contains(pos) && !replacesAir) continue;
                candidates.add(pos);
            }
        }
        candidates.sort(Comparator.comparingDouble(p -> box(p).distanceToSqr(eye)));
        if(lensSections!=null)PeekBuildingCache.interest(lensSections,eye);
        if(warm&&candidates.size()>PeekWarmup.MAX_SECTIONS)candidates.subList(PeekWarmup.MAX_SECTIONS,candidates.size()).clear();
        if(!selected.equals(candidates)){
            selected=List.copyOf(candidates);selectedSet.clear();selectedSet.addAll(selected);selectionRevision++;
            visibleOrder.clear();for(int i=0;i<selected.size();i++)visibleOrder.put(selected.get(i),i);
            selectedRegions=selected.stream().map(PeekRegion::origin).distinct().toList();
            selectedRegionSet=Set.copyOf(selectedRegions);
        }
        if(!warm)recency.viewed(selected,cache.keySet());
        for(var origin:selectedRegions)if(regionMeshes.containsKey(origin)&&regions.get(origin)==null)regions.mark(origin);
        pending.clear();
        // Edits must not wait behind hundreds of missing far sections.
        for(var pos:selected) if(cache.containsKey(pos)&&dirty.contains(pos)) pending.addLast(pos);
        for(var pos:selected) if(!cache.containsKey(pos)) pending.addLast(pos);
        var removals=new ArrayList<BlockPos>();
        for(var pos:cache.keySet())if(box(pos).distanceToSqr(eye)>(double)(distance+32)*(distance+32)||!level.hasChunkAt(pos))removals.add(pos);
        removals.forEach(this::removeMesh);
        deferredCosts.keySet().retainAll(selectedSet);
    }
    void draw(RenderLevelStageEvent event, Matrix4f projection, Vec3 normal, Vec3 sky) {
        var eye=event.getCamera().getPosition();
        if(nativeTerrain!=null)try{nativeTerrain.draw(selected,event.getModelViewMatrix(),projection,eye);}
        catch(RuntimeException failure){disableNative(failure);}
        drawCalls=0;
        if(residentOrder.isEmpty()&&!Boolean.getBoolean("reality.peekEmptyLegacyPasses"))return;
        var shader=PeekShaders.scene;
        // Bind the program/samplers once. Only three per-region uniforms need updates.
        shader.setDefaultUniforms(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS,
                event.getModelViewMatrix(),projection,Minecraft.getInstance().getWindow());
        shader.safeGetUniform("PreviewFog").set((float)sky.x,(float)sky.y,(float)sky.z,(float)PeekSession.renderDistance());
        var clip=shader.getUniform("ClipPlane");var eyeUniform=shader.getUniform("Eye");
        var atlas=Minecraft.getInstance().getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
        int activeTexture=com.mojang.blaze3d.platform.GlStateManager._getActiveTexture();
        RenderSystem.activeTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
        atlas.setBlurMipmap(false,true); // Save the caller's filter; restore it even on a failed draw.
        try {
            shader.apply();drawCalls=0;
            for(int layer=0;layer<PeekRenderLayers.COUNT;layer++) {
                boolean transparent=PeekRenderLayers.translucent(layer);
                atlas.setFilter(false,PeekRenderLayers.mipmap(layer));
                var cutoff=shader.getUniform("AlphaCutoff");
                cutoff.set(PeekRenderLayers.alphaCutoff(layer,SODIUM));cutoff.upload();
                RenderSystem.depthMask(!transparent);
                // Cutout foliage is opaque after alpha testing; blending its mip edges leaks blue sky.
                if(transparent){RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();}
                else RenderSystem.disableBlend();
                for(int i=0;i<selectedRegions.size();i++) {
                    var key=selectedRegions.get(transparent?selectedRegions.size()-1-i:i);
                    var region=regions.get(key);if(region==null||!region.hasLayer(layer))continue;
                    var origin=Vec3.atLowerCornerOf(key);
                    float offset=PeekSession.hand?1:(float)origin.subtract(PeekSession.center).dot(normal);
                    clip.set((float)normal.x,(float)normal.y,(float)normal.z,offset);clip.upload();
                    eyeUniform.set((float)(eye.x-origin.x),(float)(eye.y-origin.y),(float)(eye.z-origin.z));eyeUniform.upload();
                    shader.MODEL_VIEW_MATRIX.set(new Matrix4f(event.getModelViewMatrix()).translate((float)(origin.x-eye.x),
                            (float)(origin.y-eye.y),(float)(origin.z-eye.z)));shader.MODEL_VIEW_MATRIX.upload();
                    region.select(residentOrder,selectionRevision);
                    if(region.draw(layer))drawCalls++;
                }
            }
        }finally{
            com.mojang.blaze3d.vertex.VertexBuffer.unbind();shader.clear();
            RenderSystem.activeTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);atlas.restoreLastBlurMipmap();
            RenderSystem.activeTexture(activeTexture);RenderSystem.depthMask(true);
        }
    }
    /** The pack's own terrain/shadow programs consume the preserved Iris extended vertices. */
    void drawIris(Matrix4f view,Matrix4f projection,Vec3 eye,boolean transparent,boolean shadow){
        // Runs INSIDE the independent Iris pipeline: Sodium's Iris adapter selects that
        // pipeline's terrain/shadow programs and framebuffers, never the main world's.
        if(!transparent&&nativeTerrain!=null)try {
            nativeTerrain.draw(selected.stream().filter(p->shadow?PeekIrisPipeline.shadowVisible(box(p)):visible(box(p))).toList(),view,projection,eye);
        }catch(RuntimeException failure){disableNative(failure);}
        if(residentOrder.isEmpty()&&!Boolean.getBoolean("reality.peekEmptyLegacyPasses"))return;
        var mc=Minecraft.getInstance();
        var atlas=mc.getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
        var order=new HashMap<BlockPos,Integer>();
        residentOrder.forEach((p,i)->{if(shadow?PeekIrisPipeline.shadowVisible(box(p)):visible(box(p)))order.put(p,i);});
        RenderSystem.setShaderTexture(0,net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
        mc.gameRenderer.lightTexture().turnOnLightLayer();
        atlas.setBlurMipmap(false,true);
        try{
            RenderSystem.enableDepthTest();RenderSystem.depthFunc(org.lwjgl.opengl.GL11.GL_LEQUAL);RenderSystem.depthMask(true);
            if(shadow)RenderSystem.disableCull();else RenderSystem.enableCull();
            for(int layer=0;layer<PeekRenderLayers.COUNT;layer++){
                if(PeekRenderLayers.translucent(layer)!=transparent)continue;
                if(!shadow)PeekIrisPipeline.phase(switch(layer){case 0->"TERRAIN_SOLID";case 1->"TERRAIN_CUTOUT_MIPPED";case 2->"TERRAIN_CUTOUT";case 3->"TERRAIN_TRANSLUCENT";default->"TRIPWIRE";});
                if(transparent){RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();}else RenderSystem.disableBlend();
                atlas.setFilter(false,PeekRenderLayers.mipmap(layer));
                var shader=PeekIrisPipeline.shader(layer,shadow);RenderSystem.setShader(()->shader);
                for(int i=0;i<selectedRegions.size();i++){
                    var key=selectedRegions.get(transparent?selectedRegions.size()-1-i:i);var region=regions.get(key);
                    if(region==null||!region.hasLayer(layer))continue;
                    region.select(order,++irisCommandRevision);
                    var matrix=new Matrix4f(view).translate((float)(key.getX()-eye.x),(float)(key.getY()-eye.y),(float)(key.getZ()-eye.z));
                    shader.setDefaultUniforms(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS,matrix,projection,mc.getWindow());
                    shader.apply();region.draw(layer);shader.clear();
                }
            }
        }finally{com.mojang.blaze3d.vertex.VertexBuffer.unbind();atlas.restoreLastBlurMipmap();}
    }
    private long irisCommandRevision;
    String status() {
        long ready=selected.stream().filter(cache::containsKey).count();
        return (preparing?"预热":"可见")+"：窥视距离 "+PeekSession.renderDistance()+" 格；可见分段 "+ready+" / "+selected.size()
                +"；缓存 "+cache.size()+" 段，约 "+(bytes/1024/1024)+" MiB（预算 "+(PeekWarmup.VIEW_MAX_BYTES/1024/1024)+" MiB，预热接纳上限 "+(PeekWarmup.MAX_BYTES/1024/1024)+" MiB）。"
                +"选区 "+String.format(java.util.Locale.ROOT,"%.2f",selectionMillis)+" ms（峰值 "+String.format(java.util.Locale.ROOT,"%.2f",maxSelectionMillis)+" ms）；预算淘汰 "+budgetEvictions+" 段；"
                +"累计预热 "+warmBuilds+" 段；待替换区域 "+regions.pending()+"；预算等待 "+deferredCosts.size()+" 段（拒绝重编译 "+refusedBuilds+"）；地形绘制 "+drawCalls+" 批 / 帧；累计编译 "+builtSections+" 段；区域上传 "+regionBuilds+" 次（最近 "+String.format(java.util.Locale.ROOT,"%.2f",regionMillis)+" ms）；最近一段 "+String.format(java.util.Locale.ROOT,"%.2f",buildMillis)+" ms。"
                +(nativeTerrain==null?" 原地形后端。":nativeTerrain.status()+"原后端处理 "+nativeFallbacks+" 段。");
    }
    boolean visible(AABB bounds){return currentFrustum!=null&&currentFrustum.isVisible(bounds);}
    private static AABB box(BlockPos p) {return new AABB(p.getX(),p.getY(),p.getZ(),p.getX()+16,p.getY()+16,p.getZ()+16);}
    private static Vector4f point(Vec3 p) {return new Vector4f((float)p.x,(float)p.y,(float)p.z,1);}
    private void clearMeshes(){if(nativeTerrain!=null){nativeTerrain.close();nativeTerrain=null;}regions.clear();regionMeshes.clear();residentRevision=-1;regionBuilds=0;regionMillis=0;deferredCosts.clear();costs.clear();recency.clear();budgetEvictions=0;selectedSet.clear();residentOrder.clear();refusedBuilds=0;selectedRegions=List.of();selectedRegionSet=Set.of();visibleOrder.clear();drawCalls=0;cache.values().forEach(PeekMesh::close);cache.clear();resident=false;dirty.clear();pending.clear();bytes=0;selected=List.of();}
    @Override public void close(){clearMeshes();nativeFailed=false;nativeFallbacks=0;snapshot=null;positionSections=new PeekSectionPresence(List.of());nextSelection=0;nextMotionSelection=0;nextAppearance=0;builtSections=0;warmBuilds=0;preparing=false;buildMillis=0;selectionMillis=0;maxSelectionMillis=0;currentFrustum=null;}
}
