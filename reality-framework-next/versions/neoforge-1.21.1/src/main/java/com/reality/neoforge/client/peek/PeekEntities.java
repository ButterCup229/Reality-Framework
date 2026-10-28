package com.reality.neoforge.client.peek;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.reality.neoforge.entity.EntityRealityService;
import com.reality.neoforge.client.render.entity.ClientEntityTextureOverride;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import java.util.*;

/** Never renders or ticks the real entity. All animation fields written below belong to unspawned copies. */
final class PeekEntities {
    private static final Map<UUID, Entity> copies = new HashMap<>();
    private static Map<UUID, String> appearances = Map.of();
    private static ByteBufferBuilder allocator;
    private static MultiBufferSource.BufferSource buffers;
    private static final EquipmentSlot[] EQUIPMENT=EquipmentSlot.values();
    private static int generation;
    private static boolean pending;
    private static List<Entity> prepared=List.of();
    private static long requested = Long.MIN_VALUE;
    static void clear() { if(allocator!=null){allocator.close();allocator=null;buffers=null;} copies.clear(); prepared=List.of(); appearances = Map.of(); generation++; pending=false; requested=Long.MIN_VALUE; }
    static void request(List<Entity> entities) {
        if(PublishedPeek.hasSource()){PublishedPeek.entities(entities);return;}
        var mc = Minecraft.getInstance();
        if (pending || requested != Long.MIN_VALUE && mc.level.getGameTime()-requested < 10) return;
        var server = mc.getSingleplayerServer();
        if (server == null) return;
        pending=true; requested=mc.level.getGameTime();
        int token=generation;
        var ids=entities.stream().map(Entity::getUUID).toList();
        var observer=mc.player.getUUID();
        var dimension=mc.level.dimension();
        var values=Map.copyOf(PeekSession.overrides);
        double maxDistanceSquared=(double)PeekSession.renderDistance()*PeekSession.renderDistance();
        server.execute(() -> {
            Map<UUID,String> result=new HashMap<>();
            try {
                var player=server.getPlayerList().getPlayer(observer);
                if (player != null && player.isCreative() && player.level().dimension().equals(dimension))
                    for (var id:ids) if (player.serverLevel().getEntity(id) instanceof LivingEntity real && real.distanceToSqr(player)<maxDistanceSquared)
                        result.put(id,EntityRealityService.previewAppearance(real,player,values));
            } catch (RuntimeException failure) {
                com.reality.neoforge.RealityMod.LOGGER.warn("Read-only peek entity query failed", failure);
            } finally {
                var snapshot=Map.copyOf(result);
                mc.execute(() -> { if (token==generation) { appearances=snapshot; pending=false; } });
            }
        });
    }
    static void render(RenderLevelStageEvent event, Matrix4f projection, java.util.function.Predicate<net.minecraft.world.phys.AABB> inWindow) {
        prepare(event,inWindow,false);
        renderPrepared(event,projection,inWindow,false);
    }
    /** Select the union once: the shadow pass must not evict the color pass's proxies. */
    static void prepare(RenderLevelStageEvent event,java.util.function.Predicate<net.minecraft.world.phys.AABB> inWindow,boolean shadows) {
        var mc=Minecraft.getInstance();
        var camera=event.getCamera().getPosition();
        // Nearest bounded candidates, independent of the world's insertion/iteration order.
        Comparator<Entity> order=Comparator.comparingDouble((Entity e)->e.position().distanceToSqr(camera)).thenComparing(Entity::getUUID);
        var nearest=new PriorityQueue<Entity>(65,order.reversed());
        for (var entity:mc.level.entitiesForRendering())
            if ((entity instanceof LivingEntity||entity instanceof net.minecraft.world.entity.item.ItemEntity) && (entity!=mc.getCameraEntity()||shadows) && !entity.isRemoved()
                    && !entity.isInvisibleTo(mc.player) && entity.position().distanceTo(camera)<PeekSession.renderDistance()
                    && (event.getFrustum().isVisible(bounds(entity)) && inWindow.test(bounds(entity)) || shadows&&PeekIrisPipeline.shadowVisible(bounds(entity)))) {
                if(nearest.size()<64)nearest.add(entity);else if(order.compare(entity,nearest.peek())<0){nearest.remove();nearest.add(entity);}
            }
        prepared=new ArrayList<>(nearest);prepared.sort(order);
        if(!PeekSession.demo)request(prepared);
        copies.keySet().retainAll(prepared.stream().map(Entity::getUUID).toList());
    }
    static void renderPrepared(RenderLevelStageEvent event,Matrix4f projection,java.util.function.Predicate<net.minecraft.world.phys.AABB> visibleBounds,boolean onlyPlayers) {
        var mc=Minecraft.getInstance();var camera=event.getCamera().getPosition();
        var visible=prepared.stream().filter(e->(e!=mc.getCameraEntity()||PeekIrisPipeline.shadowPass())&&(!onlyPlayers||e instanceof Player)&&visibleBounds.test(bounds(e))).toList();
        if(visible.isEmpty())return;
        var oldProjection=new Matrix4f(RenderSystem.getProjectionMatrix());
        var oldSorting=RenderSystem.getVertexSorting();
        var modelView=RenderSystem.getModelViewStack();
        modelView.pushMatrix(); modelView.set(event.getModelViewMatrix()); RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
        try {
            if(allocator==null){allocator=new ByteBufferBuilder(262144);buffers=MultiBufferSource.immediate(allocator);}
            float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
            for (var target:visible) {
                if(target instanceof net.minecraft.world.entity.item.ItemEntity item){renderItem(item,event,partial);continue;}
                if(target instanceof net.minecraft.client.player.AbstractClientPlayer player){renderPlayer(player,event,partial);continue;}
                var real=(LivingEntity)target;
                var published=PublishedPeek.active()?PublishedPeek.entities().get(real.getUUID()):null;
                if(published!=null&&!published.visible())continue;
                String appearance=PublishedPeek.active()?(published==null?null:published.appearance()):appearances.get(real.getUUID());
                if (appearance==null && !PeekSession.demo) continue; // Wait for a server-resolved visual, not a guessed private condition.
                EntityType<?> type=real.getType();
                if (PeekSession.demo) type=EntityType.SHEEP;
                else if (!appearance.isBlank()) {
                    var key=ResourceLocation.tryParse(appearance);
                    if (key!=null && BuiltInRegistries.ENTITY_TYPE.containsKey(key)) type=BuiltInRegistries.ENTITY_TYPE.get(key);
                }
                var copy=copies.get(real.getUUID());
                if (copy==null || copy.getType()!=type) {
                    copy=type.create(mc.level);
                    if (copy==null) continue;
                    copies.put(real.getUUID(),copy);
                }
                sync(copy,real);
                if(published!=null&&published.details()!=null)visual(copy,published.details());
                var pose=new PoseStack();
                pose.translate(Mth.lerp(partial,real.xOld,real.getX())-camera.x,
                        Mth.lerp(partial,real.yOld,real.getY())-camera.y,Mth.lerp(partial,real.zOld,real.getZ())-camera.z);
                if(published!=null&&published.details()!=null){float scale=(float)published.details().scale();pose.scale(scale,scale,scale);}
                var custom=published==null?null:com.reality.neoforge.client.resource.ClientPublishedItemAssets.model(published.visualAsset());
                if(custom instanceof com.reality.neoforge.client.resource.PublishedMeshBakedModel mesh){
                    pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180-Mth.rotLerp(partial,real.yBodyRotO,real.yBodyRot)));
                    pose.translate(-.5,-.5-mesh.minY(),-.5);
                    try(var material=PeekIrisPipeline.entityMesh(buffers,type)){
                        mesh.render(pose,material.buffers(),mc.getEntityRenderDispatcher().getPackedLightCoords(real,partial),net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,false);
                    }
                    continue;
                }
                // Even an explicit native peek form must mask the ordinary observer's texture.
                try(var textureScope=ClientEntityTextureOverride.push(copy,published==null?null:published.visualAsset(),published==null||published.details()==null?Map.of():published.details().layerTextures());var equipment=new PeekEquipmentScope(copy,published==null?Map.of():published.equipment())){
                    mc.getEntityRenderDispatcher().render(copy,0,0,0,Mth.rotLerp(partial,real.yRotO,real.getYRot()),partial,pose,buffers,
                            mc.getEntityRenderDispatcher().getPackedLightCoords(real,partial));
                }
            }
            buffers.endBatch();
        } finally {
            modelView.popMatrix(); RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(oldProjection,oldSorting);
        }
    }
    private static net.minecraft.world.phys.AABB bounds(Entity entity){
        var view=PublishedPeek.entities().get(entity.getUUID());
        return view==null?entity.getBoundingBoxForCulling():com.reality.neoforge.client.render.entity.EntityVisualBounds.of(entity,view.appearance(),view.details(),view.visualAsset());
    }
    private static void renderItem(net.minecraft.world.entity.item.ItemEntity real,RenderLevelStageEvent event,float partial){
        var view=PublishedPeek.active()?PublishedPeek.items().get(real.getUUID()):null;if(view==null)return;
        var mc=Minecraft.getInstance();var previous=copies.get(real.getUUID());
        // The native copy constructor preserves bobOffs; never tick the real drop or its proxy.
        var copy=previous instanceof net.minecraft.world.entity.item.ItemEntity item&&item.bobOffs==real.bobOffs?item:real.copy();
        if(!net.minecraft.world.item.ItemStack.matches(copy.getItem(),real.getItem()))copy.setItem(real.getItem().copy());
        ((com.reality.neoforge.mixin.ItemEntityDataAccessor)copy).reality$age(real.getAge());
        copy.setPos(real.position());copy.tickCount=real.tickCount;copies.put(real.getUUID(),copy);
        var pose=new PoseStack();var camera=event.getCamera().getPosition();pose.translate(Mth.lerp(partial,real.xOld,real.getX())-camera.x,Mth.lerp(partial,real.yOld,real.getY())-camera.y,Mth.lerp(partial,real.zOld,real.getZ())-camera.z);
        try(var scope=new PeekItemScope(copy.getItem(),view)){
            mc.getEntityRenderDispatcher().render(copy,0,0,0,real.getYRot(),partial,pose,buffers,mc.getEntityRenderDispatcher().getPackedLightCoords(real,partial));
        }
    }
    private static void renderPlayer(net.minecraft.client.player.AbstractClientPlayer real,RenderLevelStageEvent event,float partial){
        var view=PublishedPeek.active()?PublishedPeek.players().get(real.getUUID()):null;
        if(view==null){if(PublishedPeek.active())return;view=new com.reality.neoforge.network.peek.PeekProjectionPayload.PlayerVisual(List.of(),Map.of());}
        var mc=Minecraft.getInstance();var old=copies.get(real.getUUID());
        var copy=old instanceof PlayerCopy player?player:new PlayerCopy(real);
        sync(copy,real);copies.put(real.getUUID(),copy);var camera=event.getCamera().getPosition();var pose=new PoseStack();pose.translate(Mth.lerp(partial,real.xOld,real.getX())-camera.x,Mth.lerp(partial,real.yOld,real.getY())-camera.y,Mth.lerp(partial,real.zOld,real.getZ())-camera.z);
        try(var scope=new PeekPlayerScope(copy,view,real);var equipment=new PeekEquipmentScope(copy,view.equipment())){
            mc.getEntityRenderDispatcher().render(copy,0,0,0,Mth.rotLerp(partial,real.yRotO,real.getYRot()),partial,pose,PeekOutlines.buffers(buffers,copy),mc.getEntityRenderDispatcher().getPackedLightCoords(real,partial));
        }
    }
    private static final class PlayerCopy extends net.minecraft.client.player.RemotePlayer {
        private final net.minecraft.client.player.AbstractClientPlayer source;
        PlayerCopy(net.minecraft.client.player.AbstractClientPlayer source){super(Minecraft.getInstance().level,source.getGameProfile());this.source=source;}
        @Override public boolean isModelPartShown(net.minecraft.world.entity.player.PlayerModelPart part){return source==null?super.isModelPartShown(part):source.isModelPartShown(part);}
        @Override public HumanoidArm getMainArm(){return source==null?super.getMainArm():source.getMainArm();}
    }
    private static void visual(Entity copy,com.reality.core.creator.content.EntityBlueprint.Visual details){
        if(copy instanceof AgeableMob age)age.setBaby(details.age().equals("baby"));
        if(copy instanceof net.minecraft.world.entity.monster.Zombie age)age.setBaby(details.age().equals("baby"));
        if(copy instanceof net.minecraft.world.entity.npc.Villager villager){var biome=BuiltInRegistries.VILLAGER_TYPE.get(ResourceLocation.parse(details.biome()));var job=BuiltInRegistries.VILLAGER_PROFESSION.get(ResourceLocation.parse(details.profession()));villager.setVillagerData(new net.minecraft.world.entity.npc.VillagerData(biome,job,details.professionLevel()));}
        if(copy instanceof LivingEntity living)for(var e:details.equipment().entrySet()){var slot=EquipmentSlot.byName(e.getKey());var stack=new net.minecraft.world.item.ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(e.getValue())));if(!net.minecraft.world.item.ItemStack.matches(living.getItemBySlot(slot),stack))living.setItemSlot(slot,stack);}
    }
    private static void sync(Entity copy, LivingEntity real) {
        copy.setPos(real.position()); copy.setXRot(real.getXRot()); copy.setYRot(real.getYRot());
        copy.xRotO=real.xRotO; copy.yRotO=real.yRotO; copy.tickCount=real.tickCount; copy.setPose(real.getPose());
        copy.setInvisible(real.isInvisible());copy.setOnGround(real.onGround());
        if (copy instanceof LivingEntity living) {
            living.yBodyRot=real.yBodyRot; living.yBodyRotO=real.yBodyRotO;
            living.yHeadRot=real.yHeadRot; living.yHeadRotO=real.yHeadRotO;
            living.attackAnim=real.attackAnim; living.oAttackAnim=real.oAttackAnim;
            living.hurtTime=real.hurtTime; living.deathTime=real.deathTime;
            living.walkAnimation.setSpeed(real.walkAnimation.speed());
            living.walkAnimation.update(real.walkAnimation.position()-living.walkAnimation.position(),1);
            for (var slot:EQUIPMENT)
                if(!net.minecraft.world.item.ItemStack.matches(living.getItemBySlot(slot),real.getItemBySlot(slot)))
                    living.setItemSlot(slot,real.getItemBySlot(slot).copy());
        }
        if (copy instanceof AgeableMob baby) baby.setBaby(real.isBaby());
        if (copy instanceof net.minecraft.world.entity.monster.Zombie baby) baby.setBaby(real.isBaby());
        if (copy instanceof net.minecraft.world.entity.npc.Villager a && real instanceof net.minecraft.world.entity.npc.Villager b) a.setVillagerData(b.getVillagerData());
        if (copy instanceof net.minecraft.world.entity.animal.Sheep a && real instanceof net.minecraft.world.entity.animal.Sheep b) { a.setColor(b.getColor()); a.setSheared(b.isSheared()); }
    }
}
