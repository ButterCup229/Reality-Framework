package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.MultiBufferSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.joml.Matrix4f;
import java.util.*;
import java.util.function.Consumer;

/** Iris renders hands before final tone mapping. Composite optical pixels afterwards,
 * at the exact hand pose captured in this frame, so they are not tone-mapped twice. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class PeekHandOverlay {
    private record Pane(PeekViewVolume.PixelRect rect,Matrix4f view,Matrix4f projection,Consumer<MultiBufferSource.BufferSource> draw){}
    private static final List<Pane> pending=new ArrayList<>(2);
    private static ByteBufferBuilder allocation;
    private static MultiBufferSource.BufferSource buffers;
    private static long draws;
    @SubscribeEvent public static void frame(RenderFrameEvent.Pre event){pending.clear();}
    public static boolean defer(PeekViewVolume.PixelRect rect,Consumer<MultiBufferSource.BufferSource> painter){
        if(!PeekIrisPipeline.enabled()||PeekIrisPipeline.active())return false;
        if(!rect.empty()&&pending.size()<2)pending.add(new Pane(rect,new Matrix4f(RenderSystem.getModelViewMatrix()),new Matrix4f(RenderSystem.getProjectionMatrix()),painter));
        return true;
    }
    static void render(){
        if(pending.isEmpty())return;
        var projection=new Matrix4f(RenderSystem.getProjectionMatrix());var sorting=RenderSystem.getVertexSorting();
        var view=RenderSystem.getModelViewStack();view.pushMatrix();
        try(var state=new PeekOverlayState()){
            for(var pane:List.copyOf(pending)){
                boolean ready=PeekSession.timepiece?PeekRenderer.prepareTimepiece(pane.rect()):PeekRenderer.prepareSurface(pane.rect());
                if(!ready)continue;
                if(allocation==null){allocation=new ByteBufferBuilder(16384);buffers=MultiBufferSource.immediate(allocation);}
                view.set(pane.view());RenderSystem.applyModelViewMatrix();RenderSystem.setProjectionMatrix(pane.projection(),VertexSorting.DISTANCE_TO_ORIGIN);
                pane.draw().accept(buffers);buffers.endBatch();draws++;
            }
        }catch(RuntimeException failure){PeekRenderer.failed(failure);}
        finally{pending.clear();view.popMatrix();RenderSystem.applyModelViewMatrix();RenderSystem.setProjectionMatrix(projection,sorting);}
    }
    static void clear(){pending.clear();if(allocation!=null){allocation.close();allocation=null;buffers=null;}}
    private PeekHandOverlay(){}
}
