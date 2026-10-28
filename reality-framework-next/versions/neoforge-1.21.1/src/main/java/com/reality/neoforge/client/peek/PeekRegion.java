package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.core.BlockPos;
import org.lwjgl.system.MemoryUtil;
import java.util.*;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL14;
import org.lwjgl.system.MemoryStack;

/** A cached 4x4x4 section batch: one VAO bind per material pass, retaining per-section visibility. */
final class PeekRegion implements AutoCloseable {
    final BlockPos origin;
    private final VertexBuffer[] buffers=new VertexBuffer[PeekRenderLayers.COUNT];
    record Span(BlockPos section,int firstIndex,int indexCount) {}
    private final List<List<Span>> spans=lists();
    private long commandRevision=-1;
    private final List<List<Span>> commands=lists();
    private static List<List<Span>> lists(){
        var result=new ArrayList<List<Span>>(PeekRenderLayers.COUNT);
        for(int i=0;i<PeekRenderLayers.COUNT;i++)result.add(new ArrayList<>());
        return result;
    }
    void select(Map<BlockPos,Integer> visible,long revision){
        if(commandRevision==revision)return;
        commandRevision=revision;
        for(int layer=0;layer<PeekRenderLayers.COUNT;layer++){
            var list=commands.get(layer);list.clear();
            for(var span:spans.get(layer))if(visible.containsKey(span.section()))list.add(span);
            list.sort(Comparator.comparingInt(span -> visible.get(span.section())));
            if(PeekRenderLayers.translucent(layer))Collections.reverse(list);
        }
    }
    PeekRegion(BlockPos origin,List<PeekMesh> meshes){
        this.origin=origin;
        var format=PeekIrisPipeline.format();
        try {
            for(int layer=0;layer<PeekRenderLayers.COUNT;layer++){
                int size=0;
                for(var mesh:meshes) for(var part:mesh.parts)
                    if(part.layer()==layer)size=Math.addExact(size,part.vertices().size());
                if(size==0)continue;
                try(var allocator=new ByteBufferBuilder(size)){
                    var packed=MemoryUtil.memByteBuffer(allocator.reserve(size),size);
                    for(var mesh:meshes) for(var part:mesh.parts) if(part.layer()==layer){
                        int first=packed.position()/format.getVertexSize()/4*6;
                        int count=part.vertices().size()/format.getVertexSize()/4*6;
                        spans.get(layer).add(new Span(mesh.origin,first,count));
                        PeekBatchGeometry.append(packed,part.vertices().unpack(),format.getVertexSize(),
                                format.getOffset(VertexFormatElement.POSITION),mesh.origin.getX()-origin.getX(),
                                mesh.origin.getY()-origin.getY(),mesh.origin.getZ()-origin.getZ());
                    }
                    int vertices=size/format.getVertexSize();
                    try(var data=new MeshData(allocator.build(),new MeshData.DrawState(format,vertices,
                            vertices/4*6,VertexFormat.Mode.QUADS,VertexFormat.IndexType.INT))){
                        var buffer=new VertexBuffer(VertexBuffer.Usage.STATIC);
                        buffers[layer]=buffer;buffer.bind();buffer.upload(data);
                    }
                }
            }
        }catch(RuntimeException failure){close();throw failure;}
        finally{VertexBuffer.unbind();}
    }
    boolean hasLayer(int layer){return buffers[layer]!=null;}
    boolean draw(int layer){
        var buffer=buffers[layer];if(buffer==null)return false;
        // Geometry stays uploaded when the camera turns; only the small command list changes.
        var commands=this.commands.get(layer);
        if(commands.isEmpty())return false;
        var type=RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS).type();
        try(var stack=MemoryStack.stackPush()){
            var counts=stack.mallocInt(commands.size());var offsets=stack.mallocPointer(commands.size());
            for(var span:commands){counts.put(span.indexCount());offsets.put((long)span.firstIndex()*type.bytes);}
            counts.flip();offsets.flip();buffer.bind();
            GL14.glMultiDrawElements(org.lwjgl.opengl.GL11.GL_TRIANGLES,counts,type.asGLType,offsets);
        }
        return true;
    }
    @Override public void close(){for(var buffer:buffers)if(buffer!=null)buffer.close();}
    static BlockPos origin(BlockPos p){return new BlockPos(PeekBatchGeometry.regionOrigin(p.getX()),
            PeekBatchGeometry.regionOrigin(p.getY()),PeekBatchGeometry.regionOrigin(p.getZ()));}
}
