package com.reality.neoforge.creator.render;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.content.ExternalEntityContentGameTests;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.entity.*;
import com.reality.neoforge.item.blueprint.*;
import com.reality.neoforge.network.peek.*;
import com.reality.neoforge.peek.PeekProjectionService;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Real published content and native objects. Transport/render pixels remain a separate client check. */
@GameTestHolder("reality") @PrefixGameTestTemplate(false)
public final class PublishedPeekGameTests {
    public static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"entitycontent:san","domain":"player","initial":50}],"canvas":{"boards":[{"id":"published-peek","name":"只读窗口","values":{},"nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:spyglass"}},
        {"id":"peek","type":"function","ability":"peek","enabled":true,"parentId":"root","params":{},"peekOverrides":[{"source":"observer","ref":"entitycontent:san","value":10}]},
        {"id":"place","type":"function","ability":"place","enabled":true,"parentId":"root","params":{}},
        {"id":"block","type":"object","kind":"block","props":{"appearance":"minecraft:stone"}},
        {"id":"peek-block","type":"function","ability":"peek","enabled":true,"parentId":"block","params":{},"peekOverrides":[{"source":"observer","ref":"entitycontent:san","value":10}]},
        {"id":"check","type":"check","mode":"all","priority":2,"conditions":[{"source":"actor","ref":"entitycontent:san","op":"<","value":20}]},
        {"id":"changed","type":"object","kind":"block","props":{"appearance":"minecraft:diamond_block"}}],"edges":[
        {"from":"root","to":"peek","port":"next","mount":true},{"from":"root","to":"place","port":"next","mount":true},{"from":"place","to":"block","port":"next"},
        {"from":"block","to":"peek-block","port":"next","mount":true},{"from":"block","to":"check","port":"next"},{"from":"check","to":"changed","port":"yes"}]}]}}}}
        """).getAsJsonObject();}
    @GameTest(template="empty",batch="published_peek",timeoutTicks=60)
    public static void actual_survival_sources_project_without_mutating_gameplay(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var original=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;var online=ExternalEditorGameTests.onlineForTest(server,actor);CreatorWorkbenchService.start(server,original.resolve("peek-qa-"+UUID.randomUUID()));
        var pos=h.absolutePos(new BlockPos(2,2,1));LivingEntity entity=null;
        try{
            mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());actor.moveTo(pos.getCenter());
            var entityDoc=ExternalEntityContentGameTests.document();ExternalContentDelivery.give(actor,entityDoc,"entity-content");var entityDef=ExternalContentCompiler.compile(entityDoc,"entity-content").entity();
            entity=EntityType.PIG.create(level);entity.setNoGravity(true);((Mob)entity).setNoAi(true);entity.moveTo(pos.getCenter().add(1,0,0));entity.getPersistentData().putUUID(BlueprintEntityRuntime.ID,entityDef.id());check(level.addFreshEntity(entity),"native entity is loaded");
            ExternalContentDelivery.give(actor,document(),"published-peek");var stack=actor.getMainHandItem();var item=BlueprintItem.definition(stack,level).orElseThrow();
            level.setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)level.getBlockEntity(pos);block.initialize(item,item.placements().values().iterator().next(),stack);
            var san=VariableId.parse("entitycontent:san");mod.getHolderBridge().ofPlayer(actor).set(san,50);actor.admin=false;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            var entityBefore=entity.getPersistentData().copy();var blockBefore=block.saveWithFullMetadata(level.registryAccess());float health=entity.getHealth();var velocity=entity.getDeltaMovement();
            var request=new PeekRequestPayload(5,0,BlockPos.ZERO,List.of(pos),List.of(entity.getUUID()));var result=PeekProjectionService.project(actor,request);
            check(result.profile()!=null,"ordinary survival holder may use published peek");check(Block.stateById(result.blocks().get(pos.asLong())).is(Blocks.DIAMOND_BLOCK),"alternate observer selects placed diamond form");
            var visual=result.entities().get(entity.getUUID());check(visual.appearance().equals("minecraft:villager")&&visual.details().profession().equals("minecraft:librarian"),"full alternate entity appearance is server resolved");
            check(mod.getPlayerStateManager().getPlayerStateService().get(actor.getUUID()).orElseThrow().effectiveRaw(san).orElseThrow()==50,"peek does not write player values");
            check(entityBefore.equals(entity.getPersistentData()),"peek does not write entity NBT");
            check(blockBefore.equals(block.saveWithFullMetadata(level.registryAccess())),"peek does not create block identity or reset progress");
            check(entity.getHealth()==health&&entity.getDeltaMovement().equals(velocity),"peek does not write health or motion");
            check(PeekProjectionService.project(actor,new PeekRequestPayload(6,2,pos,List.of(),List.of())).profile()!=null&&blockBefore.equals(block.saveWithFullMetadata(level.registryAccess())),"authorising a fresh placed source is also pure");
            // Ordinary gameplay may initialise an instance identity; do not include that separate
            // operation in the no-write boundary being asserted above.
            check(block.resolve(actor).appearance().equals("minecraft:stone")&&BlueprintEntityRuntime.view(entity,actor).selected().appearance().equals("minecraft:pig"),"real observer forms stay unchanged");
            actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);check(PeekProjectionService.project(actor,request).profile()==null,"unequipping revokes source");actor.setItemInHand(InteractionHand.OFF_HAND,stack);check(PeekProjectionService.project(actor,new PeekRequestPayload(6,1,BlockPos.ZERO,List.of(),List.of())).profile()!=null,"offhand authorisation is independent");
            check(PeekProjectionService.project(actor,new PeekRequestPayload(7,2,pos,List.of(),List.of())).profile()!=null,"loaded placed window authorises survival viewer");
            actor.setPos(pos.getX()+40,pos.getY(),pos.getZ());check(PeekProjectionService.project(actor,new PeekRequestPayload(8,2,pos,List.of(),List.of())).profile()==null,"distant source rejected without chunk loads");
            check(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(result),PeekProjectionPayload.class).equals(result),"wire projection roundtrip retains complete visual fields");
            RealityMod.LOGGER.info("PUBLISHED_PEEK_PASS survival, main/offhand, placed source, block/entity projection, no variable/health/motion/NBT writes, revocation and bounds");h.succeed();
        }finally{if(entity!=null)entity.discard();level.removeBlock(pos,false);online.run();CreatorWorkbenchService.start(server,original);actor.discard();}
    }
    private static void check(boolean value,String text){if(!value)throw new GameTestAssertException(text);}
}
