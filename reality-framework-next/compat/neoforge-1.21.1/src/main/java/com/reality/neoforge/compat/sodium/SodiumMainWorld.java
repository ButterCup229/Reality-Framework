package com.reality.neoforge.compat.sodium;

import java.lang.reflect.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;

/** Read-only, version-bounded main-world bridge. No copies of the terrain or task ownership. */
public final class SodiumMainWorld {
    public record Load(boolean available,int workers,int busy,int queued,int uploads) {}
    public record Section(boolean present,boolean built,boolean busy,int submitted,int uploaded) {}
    public record Visibility(boolean available,boolean visible) {}
    private static Object manager;
    private static Method instance,getBuilder,workers,busy,queued,isBuilt,running,pending,submitted,uploaded,isVisible;
    private static Field managerField,resultsField,sectionsField;
    private static boolean checked,supported,failed;
    private static long samples,limited;
    private static Load last=new Load(false,0,0,0,0);
    private static Method resultSize;
    public static long resultBytes(Collection<?> results){
        try{
            if(resultSize==null)resultSize=Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.compile.BuilderTaskOutput").getMethod("getResultSize");
            long bytes=0;for(var result:results)bytes+=(long)resultSize.invoke(result);return bytes;
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Audited Sodium result metric changed",error);}
    }
    private SodiumMainWorld() {}
    /** Capability gate for the production workflow. Keep version knowledge here;
     * no client classes are loaded by server-side transfer tuning. */
    public static boolean supportsBuildingWorkflow(){
        if(!checked){
            if(net.neoforged.fml.ModList.get()==null)return false;
            try{connect();}catch(ReflectiveOperationException|RuntimeException error){disable(error);}
        }
        return supported&&!failed;
    }
    private static boolean connect() throws ReflectiveOperationException {
        if(!checked){
            checked=true;
            var mods=net.neoforged.fml.ModList.get();
            supported=mods.getModContainerById("sodium").map(m->m.getModInfo().getVersion().toString())
                    .filter("0.8.13+mc1.21.1"::equals).isPresent();
            if(supported){
                var type=Class.forName("net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer");
                instance=type.getMethod("instance");managerField=type.getDeclaredField("renderSectionManager");managerField.setAccessible(true);
                var m=Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager");
                getBuilder=m.getMethod("getBuilder");resultsField=m.getDeclaredField("buildResults");resultsField.setAccessible(true);
                isVisible=m.getMethod("isSectionVisible",int.class,int.class,int.class);
                sectionsField=m.getDeclaredField("sectionByPosition");sectionsField.setAccessible(true);
                var b=Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.compile.executor.ChunkBuilder");
                workers=b.getMethod("getTotalThreadCount");busy=b.getMethod("getBusyThreadCount");queued=b.getMethod("getScheduledJobCount");
                var s=Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.RenderSection");
                isBuilt=s.getMethod("isBuilt");running=s.getMethod("getRunningJob");pending=s.getMethod("getPendingUpdate");
                submitted=s.getMethod("getLastSubmittedFrame");uploaded=s.getMethod("getLastUploadFrame");
            }
        }
        if(!supported||failed||Minecraft.getInstance().level==null)return false;
        // Resource reload/view-distance changes replace the manager without replacing the level.
        Object current=instance.invoke(null),next=managerField.get(current);
        manager=next;
        return next!=null;
    }
    public static Load sample() {
        try{
            if(!connect())return last=new Load(false,0,0,0,0);
            var builder=getBuilder.invoke(manager);int count=0;
            // ConcurrentLinkedDeque.size() traverses everything; cap inspection at the policy ceiling.
            for(var ignored:(Iterable<?>)resultsField.get(manager)){if(++count>=128)break;}
            samples++;
            return last=new Load(true,(int)workers.invoke(builder),(int)busy.invoke(builder),(int)queued.invoke(builder),count);
        }catch(ReflectiveOperationException|RuntimeException error){disable(error);return last=new Load(false,0,0,0,0);}
    }
    public static int refreshBudget(int configured) {
        // No measured gain on the audited mixed-model load: keep sampling/limiting opt-in.
        if(!Boolean.getBoolean("reality.sodiumRefreshBackpressure"))return configured;
        var load=sample();
        if(!load.available())return configured;
        int result=SodiumRefreshBudget.limit(configured,load.workers(),load.queued(),load.uploads());
        if(result<configured)limited++;
        return result;
    }
    /** Diagnostics/QA only; isBuilt alone describes an OLD mesh, not latest-target completion. */
    public static Section section(SectionPos pos) {
        try{
            if(!connect())return new Section(false,false,false,0,0);
            var map=(it.unimi.dsi.fastutil.longs.Long2ReferenceMap<?>)sectionsField.get(manager);var s=map.get(pos.asLong());
            if(s==null)return new Section(false,false,false,0,0);
            return new Section(true,(boolean)isBuilt.invoke(s),running.invoke(s)!=null||(int)pending.invoke(s)!=0,
                    (int)submitted.invoke(s),(int)uploaded.invoke(s));
        }catch(ReflectiveOperationException|RuntimeException error){disable(error);return new Section(false,false,false,0,0);}
    }
    /** Actual last-frame visibility, including Sodium's occlusion traversal.
     * QA must distinguish an unavailable bridge from a legitimately hidden section. */
    public static Visibility visibility(SectionPos pos){
        try{
            if(!connect())return new Visibility(false,false);
            return new Visibility(true,(boolean)isVisible.invoke(manager,pos.x(),pos.y(),pos.z()));
        }catch(ReflectiveOperationException|RuntimeException error){disable(error);return new Visibility(false,false);}
    }
    /** The audited renderer only marks a built hidden section pending here;
     * traversal admits its rebuild when visible. Unknown versions or missing/
     * initial sections must retain the normal notification/first-build budget. */
    public static boolean deferredRebuild(SectionPos pos){
        try{
            if(!connect())return false;
            var map=(it.unimi.dsi.fastutil.longs.Long2ReferenceMap<?>)sectionsField.get(manager);
            var section=map.get(pos.asLong());
            return section!=null&&(boolean)isBuilt.invoke(section)
                    &&!(boolean)isVisible.invoke(manager,pos.x(),pos.y(),pos.z());
        }catch(ReflectiveOperationException|RuntimeException error){disable(error);return false;}
    }
    public static String diagnostics(){return "SodiumMainWorld[samples="+samples+", limited="+limited+", load="+last+"]";}
    public static void reset(){manager=null;last=new Load(false,0,0,0,0);samples=limited=0;}
    private static void disable(Exception error){
        if(!failed)com.reality.neoforge.RealityMod.LOGGER.warn("Sodium refresh observation unavailable; keeping configured notification budget",error);
        failed=true;reset();
    }
}
