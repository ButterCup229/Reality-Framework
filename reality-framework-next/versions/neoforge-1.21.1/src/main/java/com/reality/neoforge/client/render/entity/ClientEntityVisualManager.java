package com.reality.neoforge.client.render.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientEntityProjectionCache;
import com.reality.neoforge.network.entity.ClientboundEntityProjectionPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.common.util.TriState;
import java.util.*;

/** Presentation only. Never mutates real entity data or evaluates private holder variables. */
@EventBusSubscriber(modid = RealityMod.MOD_ID, value = Dist.CLIENT)
public final class ClientEntityVisualManager {
    private static final ClientEntityVisualManager INSTANCE = new ClientEntityVisualManager();
    private final Map<UUID, Entity> dummies = new LinkedHashMap<>();
    private final Set<String> failedTypes = new HashSet<>();
    private Entity renderingDummy, renderingReal;
    public static ClientEntityVisualManager getInstance() { return INSTANCE; }
    public void clearCache() { dummies.clear(); failedTypes.clear(); }
    public void clearAll() { clearCache(); renderingDummy = null; renderingReal = null; ClientEntityTextureOverride.clear(); }
    public void remove(UUID id) { dummies.remove(id); }
    private Entity real(Entity entity) { return entity == renderingDummy ? renderingReal : entity; }
    public Boolean glowOverride(Entity entity) {
        Entity real = real(entity);
        var p = real == null ? null : ClientEntityProjectionCache.get(real);
        return p == null || p.glow() == 0 ? null : p.glow() == 2;
    }
    @SubscribeEvent public static void name(RenderNameTagEvent event) {
        var real = INSTANCE.real(event.getEntity());
        if (real == null) return;
        var p = ClientEntityProjectionCache.get(real);
        if (p == null || (!p.hasName() && !p.showHealth())) return;
        Component label = p.hasName() ? Component.literal(p.name()) : real.getDisplayName();
        if (p.showHealth()) label = label.copy().append(Component.literal(
                String.format(Locale.ROOT, " [%.1f / %.1f]", p.health(), p.maxHealth())));
        event.setContent(label);
        event.setCanRender(TriState.TRUE);
    }
    @SubscribeEvent public static void render(RenderLivingEvent.Pre<?, ?> event) {
        var manager = INSTANCE;
        LivingEntity real = event.getEntity();
        if (real == manager.renderingDummy || real instanceof net.minecraft.world.entity.player.Player
                || ClientEntityTextureOverride.active(real)) return;
        var p = ClientEntityProjectionCache.get(real);
        if(p!=null&&!p.visible()){event.setCanceled(true);return;}
        if(p!=null&&p.visualAsset()!=null&&p.visualAsset().model()){
            var model=com.reality.neoforge.client.resource.ClientPublishedItemAssets.model(p.visualAsset());
            if(model instanceof com.reality.neoforge.client.resource.PublishedMeshBakedModel mesh){
                var pose=event.getPoseStack();pose.pushPose();
                try{
                    pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180-Mth.rotLerp(event.getPartialTick(),real.yBodyRotO,real.yBodyRot)));
                    float scale=p.visual()==null?1:(float)p.visual().scale();pose.scale(scale,scale,scale);
                    pose.translate(-.5,-.5-mesh.minY(),-.5);
                    var mc=Minecraft.getInstance();boolean body=!real.isInvisible(),ghost=!body&&!real.isInvisibleTo(mc.player),glow=mc.shouldEntityAppearGlowing(real);
                    if(body||ghost||glow)mesh.render(pose,event.getMultiBufferSource(),event.getPackedLight(),net.minecraft.client.renderer.entity.LivingEntityRenderer.getOverlayCoords(real,0),!body&&!ghost&&glow,ghost?.15f:1);
                    event.setCanceled(true);
                }finally{pose.popPose();}
                var renderer=event.getRenderer();var access=(com.reality.neoforge.mixin.client.EntityRendererAccess)renderer;
                if(real instanceof Leashable leashable&&leashable.getLeashHolder()!=null)access.reality$leash(real,event.getPartialTick(),pose,event.getMultiBufferSource(),leashable.getLeashHolder());
                var label=new RenderNameTagEvent(real,real.getDisplayName(),renderer,pose,event.getMultiBufferSource(),event.getPackedLight(),event.getPartialTick());
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(label);
                if(label.canRender().isTrue()||label.canRender().isDefault()&&access.reality$shouldShowName(real))access.reality$name(real,label.getContent(),pose,event.getMultiBufferSource(),event.getPackedLight(),event.getPartialTick());
                return;
            }
        }
        if (p == null || p.disguise().isBlank() || manager.failedTypes.contains(p.disguise())) return;
        ResourceLocation key = ResourceLocation.tryParse(p.disguise());
        if (key == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(key)) return;
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(key);
        if (type == real.getType()&&p.visual()==null) return;
        try {
            Entity dummy = manager.dummies.get(real.getUUID());
            if (dummy == null || dummy.getType() != type || dummy.level() != real.level()) {
                dummy = type.create(real.level());
                if (dummy == null) return;
                manager.dummies.put(real.getUUID(), dummy);
                while (manager.dummies.size() > 4096) manager.dummies.remove(manager.dummies.keySet().iterator().next());
            }
            EntityRenderer<? super Entity> renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(dummy);
            if (renderer == null) return;
            sync(dummy, real, p);
            // A separate pose stack prevents a failing third-party renderer from corrupting the real renderer.
            PoseStack pose = new PoseStack();
            pose.last().pose().set(event.getPoseStack().last().pose());
            pose.last().normal().set(event.getPoseStack().last().normal());
            if(p.visual()!=null){float scale=(float)p.visual().scale();pose.scale(scale,scale,scale);}
            manager.renderingDummy = dummy;
            manager.renderingReal = real;
            try (var scope = ClientEntityTextureOverride.push(dummy, p.visualAsset(),p.visual()==null?Map.of():p.visual().layerTextures())) {
                renderer.render(dummy, Mth.rotLerp(event.getPartialTick(), real.yRotO, real.getYRot()),
                        event.getPartialTick(), pose, event.getMultiBufferSource(), event.getPackedLight());
            }
            event.setCanceled(true); // Cancel only after a replacement has actually rendered.
        } catch (RuntimeException failure) {
            if (manager.failedTypes.add(p.disguise()))
                RealityMod.LOGGER.warn("Entity disguise {} failed; retaining real model until reload", p.disguise(), failure);
        } finally {
            manager.renderingDummy = null;
            manager.renderingReal = null;
        }
    }
    private static void sync(Entity dummy, LivingEntity real, ClientboundEntityProjectionPayload p) {
        dummy.setPos(real.position());
        dummy.xo = real.xo; dummy.yo = real.yo; dummy.zo = real.zo;
        dummy.xRotO = real.xRotO; dummy.yRotO = real.yRotO;
        dummy.setXRot(real.getXRot()); dummy.setYRot(real.getYRot());
        dummy.setPose(real.getPose()); dummy.setOnGround(real.onGround()); dummy.tickCount = real.tickCount;
        dummy.setInvisible(real.isInvisible());
        dummy.setCustomName(p.hasName() ? Component.literal(p.name()) : real.getCustomName());
        dummy.setCustomNameVisible(p.hasName() || p.showHealth() || real.isCustomNameVisible());
        if (dummy instanceof LivingEntity living) {
            living.yBodyRot = real.yBodyRot; living.yBodyRotO = real.yBodyRotO;
            living.yHeadRot = real.yHeadRot; living.yHeadRotO = real.yHeadRotO;
            living.swinging = real.swinging; living.swingTime = real.swingTime;
            living.swingingArm = real.swingingArm; living.attackAnim = real.attackAnim;
            living.oAttackAnim = real.oAttackAnim;
            living.hurtTime = real.hurtTime; living.deathTime = real.deathTime;
            living.setHealth(real.getHealth() / real.getMaxHealth() * living.getMaxHealth());
            living.walkAnimation.setSpeed(real.walkAnimation.speed());
            living.walkAnimation.update(real.walkAnimation.position() - living.walkAnimation.position(), 1.0F);
            for (EquipmentSlot slot : EquipmentSlot.values()){
                var source=real.getItemBySlot(slot);String configured=p.visual()==null?null:p.visual().equipment().get(slot.getName());
                if(configured!=null)source=new net.minecraft.world.item.ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(configured)));
                if(!net.minecraft.world.item.ItemStack.matches(living.getItemBySlot(slot),source))living.setItemSlot(slot,source.copy());
            }
            if(p.visual()!=null){
                boolean baby=p.visual().age().equals("baby");
                if(living instanceof AgeableMob ageable)ageable.setBaby(baby);
                if(living instanceof net.minecraft.world.entity.monster.Zombie zombie)zombie.setBaby(baby);
                if(living instanceof net.minecraft.world.entity.monster.piglin.Piglin piglin)piglin.setBaby(baby);
                if(living instanceof net.minecraft.world.entity.monster.Zoglin zoglin)zoglin.setBaby(baby);
                if(living instanceof net.minecraft.world.entity.npc.VillagerDataHolder villager){var visual=p.visual();villager.setVillagerData(new net.minecraft.world.entity.npc.VillagerData(BuiltInRegistries.VILLAGER_TYPE.get(ResourceLocation.parse(visual.biome())),BuiltInRegistries.VILLAGER_PROFESSION.get(ResourceLocation.parse(visual.profession())),visual.professionLevel()));}
            }
        }
    }
}
