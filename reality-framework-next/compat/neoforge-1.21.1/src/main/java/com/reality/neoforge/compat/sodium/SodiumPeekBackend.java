package com.reality.neoforge.compat.sodium;

import com.mojang.blaze3d.systems.RenderSystem;
import com.reality.neoforge.RealityMod;
import com.reality.common.diagnostics.PipelineMetrics;
import com.reality.neoforge.client.work.ClientWorkAllocation;
import static com.reality.common.diagnostics.PipelineMetrics.Stage.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.joml.*;

/** Exact-version optional adapter. Reflection stays at this boundary, never in a block loop.
 * Owns only independent regions; borrows the main world's builder without shutting it down.
 * All methods except completion/disposal run on the render thread. Opaque terrain only for now.
 */
public final class SodiumPeekBackend implements AutoCloseable {
    public record Completed(BlockPos origin, Set<ResourceLocation> sources, Object output, Throwable failure, long bytes) {
        public Completed { sources=Set.copyOf(sources); }
    }
    private static final Class<?>[] NONE = {};
    private static final Map<String,Class<?>> CLASSES=new ConcurrentHashMap<>();
    private static final Map<List<?>,Method> METHODS=new ConcurrentHashMap<>();
    private final ClientLevel level;
    private final Object worldRenderer;
    private final Field managerField;
    private final Object builder,device;
    private final Object ownerManager,jobDurationEstimator,meshTaskSizeEstimator,uploadDurationEstimator;
    private final Object emptyModelData;
    private final Class<?> spriteApi;
    private final Object spriteUtil;
    private Object regions,renderer;
    private final Map<BlockPos,Object> sections=new HashMap<>();
    private record Drawable(Object region,int index,int flags,net.minecraft.client.renderer.texture.TextureAtlasSprite[] sprites) {}
    // Immutable descriptors of OUR uploaded sections only; no duplicated vertex or index buffers.
    private final Map<BlockPos,Drawable> drawable=new HashMap<>();
    private List<BlockPos> drawSelection=List.of();
    private final Map<Object,Object> drawLists=new LinkedHashMap<>();
    private final Set<net.minecraft.client.renderer.texture.TextureAtlasSprite> drawSprites=Collections.newSetFromMap(new IdentityHashMap<>());
    private long geometryRevision,drawRevision=-1;
    private SectionPos drawCamera;
    private Object drawIterable;
    private final SodiumPeekMailbox<BlockPos,Completed> mailbox=new SodiumPeekMailbox<>(2,SodiumPeekBackend::release);
    private final SodiumPeekGpuTimer gpuTimer=new SodiumPeekGpuTimer();
    public static Object gpuMetrics(){return SodiumPeekGpuTimer.snapshot();}
    private boolean closed;
    private int frame;
    private long submitted,uploaded,draws;
    private long loadAt,remainingDuration,estimationCalls,positiveDurationEstimates,meshSizeUpdates;
    private long lastEstimatedTaskNanos,lastEstimatedUploadNanos;
    private int loadWorkers,loadBusy,loadQueued,admissionLimit=2;
    public record WorkDiagnostics(long estimationCalls,long positiveDurationEstimates,long meshSizeUpdates,
                                  long lastEstimatedTaskNanos,long lastEstimatedUploadNanos,
                                  int workers,int busy,int queued,int admissionLimit) {}
    public WorkDiagnostics workDiagnostics(){return new WorkDiagnostics(estimationCalls,positiveDurationEstimates,
            meshSizeUpdates,lastEstimatedTaskNanos,lastEstimatedUploadNanos,loadWorkers,loadBusy,loadQueued,admissionLimit);}

    public static boolean enabled() {
        var mods=net.neoforged.fml.ModList.get();
        return SodiumPeekGate.supports(
                SodiumPeekGate.windowRequested(),
                mods.getModContainerById("minecraft").map(m->m.getModInfo().getVersion().toString()).orElse(""),
                mods.getModContainerById("sodium").map(m->m.getModInfo().getVersion().toString()).orElse(""),
                mods.getModContainerById("iris").map(m->m.getModInfo().getVersion().toString()).orElse(""),mods.isLoaded("oculus"));
    }
    public SodiumPeekBackend() {
        RenderSystem.assertOnRenderThread();
        if(!enabled())throw new IllegalStateException("Sodium peek backend is not enabled for this version");
        level=Objects.requireNonNull(Minecraft.getInstance().level);
        try {
            worldRenderer=call(null,c("render.SodiumWorldRenderer"),"instance",NONE);
            managerField=worldRenderer.getClass().getDeclaredField("renderSectionManager");managerField.setAccessible(true);
            var manager=Objects.requireNonNull(managerField.get(worldRenderer));
            ownerManager=manager;
            builder=call(manager,"getBuilder");device=field(c("gl.device.RenderDevice"),"INSTANCE");
            // Borrow predictions only, on the render thread. Never train or reconfigure Sodium's
            // shared models, worker pool or main-world result queue with our independent geometry.
            jobDurationEstimator=privateField(manager,"jobDurationEstimator");
            meshTaskSizeEstimator=privateField(manager,"meshTaskSizeEstimator");
            uploadDurationEstimator=privateField(manager,"jobUploadDurationEstimator");
            emptyModelData=field(c("services.SodiumModelData"),"EMPTY");
            spriteApi=Class.forName("net.caffeinemc.mods.sodium.api.texture.SpriteUtil");spriteUtil=field(spriteApi,"INSTANCE");
            gpu(commands->{
                regions=create("render.chunk.region.RenderRegionManager",new Class<?>[]{c("gl.device.CommandList")},commands);
                renderer=create("render.chunk.DefaultChunkRenderer",new Class<?>[]{c("gl.device.RenderDevice"),c("render.chunk.vertex.format.ChunkVertexType")},
                        device,vertexType());
            });
        }catch(ReflectiveOperationException failure){throw new IllegalStateException("Sodium peek API changed",failure);}
        catch(RuntimeException failure){close();throw failure;}
    }
    private static Object vertexType() {
        if(net.neoforged.fml.ModList.get().isLoaded("iris"))try {
            // Same pack/material map as the borrowed builder. COMPACT is invalid when Iris
            // emits its extended terrain vertices, even for a different framebuffer.
            return call(field(Class.forName("net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings"),"INSTANCE"),"getVertexFormat");
        }catch(ClassNotFoundException e){throw new IllegalStateException(e);}
        return field(c("render.chunk.vertex.format.ChunkMeshFormats"),"COMPACT");
    }
    public Object emptyModelData(){return emptyModelData;}
    public boolean currentWorld(){
        if(closed || Minecraft.getInstance().level!=level)return false;
        try{var manager=managerField.get(worldRenderer);return manager==ownerManager&&call(manager,"getBuilder")==builder;}
        catch(IllegalAccessException failure){return false;}
    }
    public boolean pending(BlockPos pos){return mailbox.pending(pos);}
    public int pendingCount(){return mailbox.size();}
    public boolean available(){
        // Ownership is checked even when the <=1 ms scheduling snapshot can be reused by submit().
        if(!currentWorld()||mailbox.size()>=2)return false;
        long now=System.nanoTime();
        if(loadAt==0||now-loadAt>=1_000_000L){
            loadWorkers=(int)call(builder,"getTotalThreadCount");
            loadBusy=(int)call(builder,"getBusyThreadCount");
            loadQueued=(int)call(builder,"getScheduledJobCount");
            // This is QUEUED estimated work, not CPU idle time; busy workers are a separate input.
            remainingDuration=(long)call(builder,"getTotalRemainingDuration",new Class<?>[]{long.class},2_000_000L);
            loadAt=now;
        }
        admissionLimit=java.lang.Math.max(1,java.lang.Math.min(2,ClientWorkAllocation.peekLimit(loadWorkers,loadBusy,loadQueued)));
        return mailbox.size()<admissionLimit&&remainingDuration>0&&loadQueued<loadWorkers*2;
    }
    public void invalidate(BlockPos pos){mailbox.invalidate(pos);}
    public void invalidateAll(){mailbox.invalidateAll();}
    public Completed poll(){var result=mailbox.poll();return result==null?null:result.value();}
    public void discardUncached(Set<BlockPos> cached) {
        sections.keySet().stream().filter(p->!cached.contains(p)&&!pending(p)).toList().forEach(this::remove);
    }

    public boolean submit(SodiumPeekSection snapshot,Set<ResourceLocation> sources,Vec3 eye) {
        RenderSystem.assertOnRenderThread();
        if(!available())return false;
        var pos=snapshot.origin();
        // Sodium's cloning API uses getChunk; guard ALL columns before invoking it.
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)
            if(level.getChunkSource().getChunk((pos.getX()>>4)+x,(pos.getZ()>>4)+z,ChunkStatus.FULL,false)==null)return false;
        var ticket=mailbox.reserve(pos);if(ticket==null)return false;
        var immutableSources=Set.copyOf(sources);
        try (var metric=PipelineMetrics.begin(PEEK_CLONE).units(1)) {
            var cache=create("world.cloned.ClonedChunkSectionCache",new Class<?>[]{net.minecraft.world.level.Level.class},level);
            var clones=Array.newInstance(c("world.cloned.ClonedChunkSection"),27);
            for(int y=0;y<3;y++)for(int z=0;z<3;z++)for(int x=0;x<3;x++)
                Array.set(clones,(y*3+z)*3+x,call(cache,"acquire",new Class<?>[]{int.class,int.class,int.class},
                        (pos.getX()>>4)+x-1,(pos.getY()>>4)+y-1,(pos.getZ()>>4)+z-1));
            var context=create("world.cloned.ChunkRenderContext",new Class<?>[]{SectionPos.class,clones.getClass(),BoundingBox.class,List.class},
                    SectionPos.of(pos),clones,new BoundingBox(pos.getX()-2,pos.getY()-2,pos.getZ()-2,pos.getX()+17,pos.getY()+17,pos.getZ()+17),List.of());
            ((SodiumPeekCarrier)context).reality$attachPeekSection(snapshot);
            var section=sections.computeIfAbsent(pos,p->{
                Object region=call(regions,"createForChunk",new Class<?>[]{int.class,int.class,int.class},p.getX()>>4,p.getY()>>4,p.getZ()>>4);
                Object value=create("render.chunk.RenderSection",new Class<?>[]{c("render.chunk.region.RenderRegion"),int.class,int.class,int.class},region,p.getX()>>4,p.getY()>>4,p.getZ()>>4);
                call(region,"addSection",new Class<?>[]{c("render.chunk.RenderSection")},value);return value;
            });
            Object task=create("render.chunk.compile.tasks.ChunkBuilderMeshingTask",new Class<?>[]{c("render.chunk.RenderSection"),int.class,Vector3dc.class,c("world.cloned.ChunkRenderContext"),c("render.chunk.translucent_sorting.SortBehavior"),boolean.class},
                    section,++frame,new Vector3d(eye.x,eye.y,eye.z),context,field(c("render.chunk.translucent_sorting.SortBehavior"),"OFF"),false);
            // Match Sodium's createRebuildTask contract while keeping OUR alternate-world context.
            // Uninitialized duration estimates were zero, making owned queued work invisible to
            // the shared builder's remaining-duration budget.
            call(task,"calculateEstimations",new Class<?>[]{c("render.chunk.compile.estimation.JobDurationEstimator"),
                    c("render.chunk.compile.estimation.MeshTaskSizeEstimator"),c("render.chunk.compile.estimation.UploadDurationEstimator")},
                    jobDurationEstimator,meshTaskSizeEstimator,uploadDurationEstimator);
            estimationCalls++;
            lastEstimatedTaskNanos=(long)call(task,"getEstimatedDuration");
            lastEstimatedUploadNanos=(long)call(task,"getEstimatedUploadDuration");
            if(lastEstimatedTaskNanos>0)positiveDurationEstimates++;
            Consumer<Object> callback=result->{
                SodiumPeekWorkMetric.discard(task);
                Object output=null;
                try {
                    output=call(result,"unwrap");
                    if(output==null)throw new IllegalStateException("Unexpected empty Sodium result");
                    long bytes=128+64L*immutableSources.size()+2*(long)call(output,"getResultSize");
                    mailbox.complete(ticket,new Completed(pos,immutableSources,output,null,bytes));
                }catch(Throwable failure){
                    release(new Completed(pos,immutableSources,output,null,0));
                    mailbox.complete(ticket,new Completed(pos,immutableSources,null,failure,0));
                }
            };
            SodiumPeekWorkMetric.queued(task);
            Object job=call(builder,"scheduleTask",new Class<?>[]{c("render.chunk.compile.tasks.ChunkBuilderTask"),boolean.class,Consumer.class,boolean.class},task,false,callback,false);
            loadAt=0; // Our new queued work invalidates the short-lived admission snapshot.
            mailbox.bind(ticket,()->{try{call(job,"setCancelled");}catch(RuntimeException failure){RealityMod.LOGGER.warn("Peek job cancellation failed",failure);}});
            submitted++;return true;
        }catch(RuntimeException failure){
            mailbox.complete(ticket,new Completed(pos,immutableSources,null,failure,0));return true;
        }
    }
    public void upload(Completed result) {
        try(var metric=PipelineMetrics.begin(PEEK_UPLOAD).units(1).bytes(result.output()==null?0:(long)call(result.output(),"getResultSize"))){uploadResult(result);}
    }
    private void uploadResult(Completed result) {
        RenderSystem.assertOnRenderThread();
        if(!currentWorld() || result.failure()!=null)throw new IllegalStateException("Invalid peek upload",result.failure());
        gpu(commands->{
            call(regions,"update");
            Object section=sections.get(result.origin());
            if(section==null || field(result.output(),"render")!=section)throw new IllegalStateException("Stale peek section");
            long resultSize=(long)call(result.output(),"getResultSize");
            Object info=field(result.output(),"info");call(section,"setInfo",new Class<?>[]{c("render.chunk.data.BuiltSectionInfo")},info);
            call(regions,"uploadResults",new Class<?>[]{c("gl.device.CommandList"),Collection.class},commands,List.of(result.output()));uploaded++;
            // This section belongs only to us. Future native estimates can reuse its real size
            // without inserting our samples into the main world's estimator training batches.
            call(section,"setLastMeshResultSize",new Class<?>[]{long.class},resultSize);meshSizeUpdates++;
            drawable.put(result.origin(),new Drawable(call(section,"getRegion"),(int)call(section,"getSectionIndex"),
                    (int)call(section,"getFlags"),(net.minecraft.client.renderer.texture.TextureAtlasSprite[])call(section,"getAnimatedSprites")));
            geometryRevision++;
        });
    }
    public void remove(BlockPos pos) {
        RenderSystem.assertOnRenderThread();mailbox.invalidate(pos);drawable.remove(pos);geometryRevision++;
        Object section=sections.remove(pos);if(section==null)return;
        gpu(commands->{
            Object region=call(section,"getRegion");call(region,"removeSection",new Class<?>[]{c("render.chunk.RenderSection")},section);
            call(region,"clearAllCachedBatches");call(section,"delete");call(regions,"update");
        });
    }
    public void draw(List<BlockPos> selected,Matrix4f view,Matrix4f projection,Vec3 eye) {
        try(var metric=PipelineMetrics.begin(PEEK_DRAW).units(selected.size())){drawSelected(selected,view,projection,eye);}
    }
    private void drawSelected(List<BlockPos> selected,Matrix4f view,Matrix4f projection,Vec3 eye) {
        RenderSystem.assertOnRenderThread();if(closed || drawable.isEmpty())return;
        gpu(commands->{
            boolean rebuild=drawRevision!=geometryRevision||!drawSelection.equals(selected);
            if(rebuild){
            drawLists.clear();drawSprites.clear();
            for(var pos:selected){
                var section=drawable.get(pos);if(section==null)continue;
                var sprites=section.sprites();
                if(sprites!=null)Collections.addAll(drawSprites,sprites);
                Object region=section.region();Object list=drawLists.get(region);
                if(list==null){list=call(region,"getRenderList");call(list,"reset",new Class<?>[]{int.class,boolean.class},++frame,true);drawLists.put(region,list);}
                call(list,"add",new Class<?>[]{int.class,int.class},section.index(),section.flags());
            }
            drawSelection=List.copyOf(selected);drawRevision=geometryRevision;
            }
            for(var sprite:drawSprites)call(spriteUtil,spriteApi,"markSpriteActive",new Class<?>[]{net.minecraft.client.renderer.texture.TextureAtlasSprite.class},sprite);
            // prepareForRender invalidates cached draw commands when camera/selection changes.
            var cameraSection=SectionPos.of(BlockPos.containing(eye));
            if(rebuild||!cameraSection.equals(drawCamera)){
                for(var list:drawLists.values())call(list,"prepareForRender",new Class<?>[]{SectionPos.class,c("render.chunk.lists.SortItemsProvider")},cameraSection,null);
                drawCamera=cameraSection;
            }
            if(drawIterable==null)drawIterable=Proxy.newProxyInstance(c("render.chunk.lists.ChunkRenderListIterable").getClassLoader(),new Class<?>[]{c("render.chunk.lists.ChunkRenderListIterable")},(proxy,method,args)->{
                if(method.getName().equals("iterator"))return drawLists.values().iterator();
                throw new UnsupportedOperationException(method.toString());
            });
            Object matrices=create("render.chunk.ChunkRenderMatrices",new Class<?>[]{Matrix4fc.class,Matrix4fc.class},projection,view);
            Object camera=create("render.viewport.CameraTransform",new Class<?>[]{double.class,double.class,double.class},eye.x,eye.y,eye.z);
            boolean timing=gpuTimer.begin();
            try{for(var pass:(Object[])field(c("render.chunk.terrain.DefaultTerrainRenderPasses"),"ALL")) {
                if((boolean)call(pass,"isTranslucent"))continue;
                call(renderer,"render",new Class<?>[]{c("render.chunk.ChunkRenderMatrices"),c("gl.device.CommandList"),c("render.chunk.lists.ChunkRenderListIterable"),c("render.chunk.terrain.TerrainRenderPass"),c("render.viewport.CameraTransform"),boolean.class},matrices,commands,drawIterable,pass,camera,true);
            }}finally{if(timing)gpuTimer.end();}
            draws++;
        });
    }
    public String status(){return " Sodium 独立地形：任务 "+submitted+"，上传 "+uploaded+"，绘制 "+draws+"，在途 "+mailbox.size()
            +" / "+admissionLimit+"（硬上限 2）；原生估计 "+estimationCalls+" 次（正耗时 "+positiveDurationEstimates+"）。";}
    public long uploads(){return uploaded;}
    public long draws(){return draws;}
    public static void release(Completed result) {
        if(result.output()!=null)try{call(result.output(),"destroy");}catch(RuntimeException failure){RealityMod.LOGGER.error("Peek native result disposal failed",failure);}
    }
    @Override public void close(){
        RenderSystem.assertOnRenderThread();if(closed)return;closed=true;mailbox.close();drawable.clear();
        gpuTimer.close();
        drawLists.clear();drawSprites.clear();drawSelection=List.of();drawIterable=null;
        if(renderer==null&&regions==null){sections.clear();return;}
        gpu(commands->{
            try{if(renderer!=null)call(renderer,"delete",new Class<?>[]{c("gl.device.CommandList")},commands);}
            finally{renderer=null;try{if(regions!=null)call(regions,"delete",new Class<?>[]{c("gl.device.CommandList")},commands);}finally{regions=null;sections.clear();}}
        });
    }
    private void gpu(Consumer<Object> action) {
        try(var state=new SodiumPeekGlState()) {
            call(null,c("gl.device.RenderDevice"),"enterManagedCode",NONE);
            try(var commands=(AutoCloseable)call(device,c("gl.device.RenderDevice"),"createCommandList",NONE)){action.accept(commands);}
            finally{call(null,c("gl.device.RenderDevice"),"exitManagedCode",NONE);}
        }catch(RuntimeException failure){throw failure;}catch(Exception failure){throw new IllegalStateException(failure);}
    }
    private static Class<?> c(String suffix){return CLASSES.computeIfAbsent(suffix,key->{try{return Class.forName("net.caffeinemc.mods.sodium.client."+key);}catch(ClassNotFoundException e){throw new IllegalStateException(e);}});}
    private static Object create(String suffix,Class<?>[] types,Object...args){try{return c(suffix).getConstructor(types).newInstance(args);}catch(ReflectiveOperationException e){throw new IllegalStateException("Sodium constructor: "+suffix,e);}}
    private static Object field(Object owner,String name){try{return (owner instanceof Class<?> type?type:owner.getClass()).getField(name).get(owner instanceof Class<?>?null:owner);}catch(ReflectiveOperationException e){throw new IllegalStateException("Sodium field: "+name,e);}}
    private static Object privateField(Object owner,String name)throws ReflectiveOperationException{
        var field=owner.getClass().getDeclaredField(name);field.setAccessible(true);return Objects.requireNonNull(field.get(owner));
    }
    private static Object call(Object owner,String name){return call(owner,owner.getClass(),name,NONE);}
    private static Object call(Object owner,String name,Class<?>[] types,Object...args){return call(owner,owner.getClass(),name,types,args);}
    private static Object call(Object owner,Class<?> type,String name,Class<?>[] types,Object...args){
        try {
            var key=List.of(type,name,List.of(types));
            var method=METHODS.computeIfAbsent(key,k->{try{return type.getMethod(name,types);}catch(NoSuchMethodException e){throw new IllegalStateException(e);}});
            return method.invoke(owner,args);
        }catch(ReflectiveOperationException e){throw new IllegalStateException("Sodium method: "+name,e);}
    }
}
