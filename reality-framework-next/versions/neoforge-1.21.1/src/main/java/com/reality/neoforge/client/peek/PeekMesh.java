package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.vertex.*;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.neoforge.client.render.block.PublishedBlockTextures;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import java.util.*;

/** One independent 16-cube section, including a halo for cross-section face culling and lighting. */
final class PeekMesh implements AutoCloseable {
    final BlockPos origin;
    record Part(int layer,PeekVertexData vertices) {}
    final List<Part> parts=new ArrayList<>();
    private final Set<ResourceLocation> sourceTypes=new HashSet<>();
    boolean dependsOn(Set<ResourceLocation> types){return !Collections.disjoint(sourceTypes,types);}
    long bytes;
    final boolean nativeTerrain;
    /** Metadata entry: native geometry is owned by the optional backend, not by PeekRegion. */
    PeekMesh(BlockPos origin,Set<ResourceLocation> sources,long bytes) {
        this.origin=origin.immutable();sourceTypes.addAll(sources);this.bytes=bytes;nativeTerrain=true;
    }
    PeekMesh(BlockPos origin, PeekSceneSnapshot snapshot) {
        nativeTerrain=false;
        this.origin = origin.immutable();
        var mc = Minecraft.getInstance();
        var level = mc.level;
        var states = new HashMap<BlockPos, BlockState>();
        var textures = new HashMap<BlockPos,VisualAssetReference>();
        var sourceBlocks=Collections.newSetFromMap(new IdentityHashMap<net.minecraft.world.level.block.Block,Boolean>());
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-1,-1,-1), origin.offset(16,16,16))) {
            if (!level.hasChunkAt(pos) || level.isOutsideBuildHeight(pos)) continue;
            var stable=pos.immutable();
            var original=level.getBlockState(pos);sourceBlocks.add(original.getBlock());
            states.put(stable, snapshot.visual(pos, original));
            var texture=snapshot.textures().get(pos);if(texture!=null)textures.put(stable,texture);
        }
        for(var block:sourceBlocks)sourceTypes.add(BuiltInRegistries.BLOCK.getKey(block));
        for (var object : snapshot.objects()) {
            var state = PeekSceneSnapshot.state(object.renderDefinitionRef());
            if (state == null) continue;
            var b = object.getWorldBounds();
            int x0 = Math.max(origin.getX()-1, (int)Math.floor(b.minX()));
            int x1 = Math.min(origin.getX()+16, (int)Math.floor(b.maxX()-1e-5));
            int y0 = Math.max(origin.getY()-1, (int)Math.floor(b.minY()));
            int y1 = Math.min(origin.getY()+16, (int)Math.floor(b.maxY()-1e-5));
            int z0 = Math.max(origin.getZ()-1, (int)Math.floor(b.minZ()));
            int z1 = Math.min(origin.getZ()+16, (int)Math.floor(b.maxZ()-1e-5));
            for (int x=x0;x<=x1;x++) for (int y=y0;y<=y1;y++) for (int z=z0;z<=z1;z++) {
                var pos=new BlockPos(x,y,z);
                if (level.hasChunkAt(pos)) {states.put(pos,state);textures.remove(pos);}
            }
        }
        bytes=128L+64L*sourceTypes.size();
        var view = new PeekBlockView(level, states);
        var pose = new PoseStack();
        var random=RandomSource.create(0);
        var allocators = new LinkedHashMap<RenderType, ByteBufferBuilder>();
        var builders = new LinkedHashMap<RenderType, BufferBuilder>();
        var consumers = new HashMap<RenderType,VertexConsumer>();
        var vertexFormat=PeekIrisPipeline.format();boolean iris=vertexFormat!=PeekVertexFormats.BLOCK;
        try {
            for (BlockPos pos : BlockPos.betweenClosed(origin, origin.offset(15,15,15))) {
                var state = states.get(pos);
                if (state == null || state.isAir() && state.getFluidState().isEmpty() && !textures.containsKey(pos)) continue;
                var fluid=state.getFluidState();
                if(!fluid.isEmpty()){
                    var layer=net.minecraft.client.renderer.ItemBlockRenderTypes.getRenderLayer(fluid);
                    var builder=builders.computeIfAbsent(layer,key->{var allocation=new ByteBufferBuilder(262144);allocators.put(key,allocation);return new BufferBuilder(allocation,VertexFormat.Mode.QUADS,vertexFormat);});
                    var consumer=consumers.computeIfAbsent(layer,key->iris?builder:new PeekVertexConsumer(builder));
                    if(iris)PeekIrisPipeline.beginBlock(builder,fluid.createLegacyBlock(),pos,origin);
                    mc.getBlockRenderer().renderLiquid(pos,view,consumer,state,fluid);
                    if(iris)PeekIrisPipeline.endBlock(builder);
                }
                var custom=com.reality.neoforge.client.resource.ClientPublishedItemAssets.model(textures.get(pos));
                if(custom instanceof com.reality.neoforge.client.resource.PublishedMeshBakedModel mesh&&mesh.animated())continue;
                if(state.getRenderShape()!=RenderShape.MODEL&&custom==null)continue;
                var model = custom==null?mc.getBlockRenderer().getBlockModel(state):custom;
                // This is an alternate observer. Bind only its server-resolved reference;
                // asking the normal world model for data would select the ordinary view.
                var data = PublishedBlockTextures.withTexture(custom==null?view.modelData(model,pos,state):ModelData.EMPTY,textures.get(pos));
                long seed = state.getSeed(pos);
                pose.pushPose();
                pose.translate(pos.getX()-origin.getX(), pos.getY()-origin.getY(), pos.getZ()-origin.getZ());
                random.setSeed(seed);
                for (var layer : model.getRenderTypes(state, random, data)) {
                    var builder = builders.computeIfAbsent(layer, key -> {
                        var allocator = new ByteBufferBuilder(262144);
                        allocators.put(key, allocator);
                        return new BufferBuilder(allocator, VertexFormat.Mode.QUADS, vertexFormat);
                    });
                    var consumer=consumers.computeIfAbsent(layer,key->iris?builder:new PeekVertexConsumer(builder));
                    if(iris)PeekIrisPipeline.beginBlock(builder,state,pos,origin);
                    random.setSeed(seed);
                    mc.getBlockRenderer().getModelRenderer().tesselateBlock(view, model, state, pos, pose,
                            consumer, true, random, seed, OverlayTexture.NO_OVERLAY, data, layer);
                    if(iris)PeekIrisPipeline.endBlock(builder);
                }
                pose.popPose();

            }
            for (var entry : builders.entrySet()) {
                var mesh = entry.getValue().build();
                if (mesh == null) continue;
                try(mesh){
                    // Iris can extend BufferBuilder's BLOCK format while shaders are enabled.
                    // Our independent scene shader consumes only vanilla fields. Repack by the
                    // actual mesh format, preserving color/UV/light exactly, not by a fixed prefix.
                    var source=mesh.drawState().format();
                    var target=vertexFormat;
                    var fields=new ArrayList<PeekVertexLayout.Field>();
                    for(var element:target.getElements()){
                        if(!source.contains(element))throw new IllegalStateException("Peek mesh lacks "+element);
                        fields.add(new PeekVertexLayout.Field(source.getOffset(element),target.getOffset(element),element.byteSize()));
                    }
                    var vertices=PeekVertexLayout.copy(mesh.vertexBuffer(),mesh.drawState().vertexCount(),
                            source.getVertexSize(),target.getVertexSize(),fields);
                    var packed=new PeekVertexData(vertices);
                    parts.add(new Part(layer(entry.getKey()),packed));
                    // Budget both retained CPU geometry and regional GPU geometry, plus worst-case indices.
                    bytes += packed.storedSize()+(long)vertices.length+(long)mesh.drawState().indexCount()*4;
                }
            }
        } catch (RuntimeException ex) { close(); throw ex; }
        finally { VertexBuffer.unbind(); allocators.values().forEach(ByteBufferBuilder::close); }
    }
    private static int layer(RenderType type){
        if(type==RenderType.solid())return PeekRenderLayers.SOLID;
        if(type==RenderType.translucent())return PeekRenderLayers.TRANSLUCENT;
        if(type==RenderType.tripwire())return PeekRenderLayers.TRIPWIRE;
        return type==RenderType.cutoutMipped()?PeekRenderLayers.CUTOUT_MIPPED:PeekRenderLayers.CUTOUT;
    }
    @Override public void close() { parts.clear();sourceTypes.clear(); }
}
