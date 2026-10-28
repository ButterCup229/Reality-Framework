package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.content.ExternalContentDelivery;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import java.util.function.Consumer;

/** Short real-native regression for cancellation, surviving originals and final consumption. */
@GameTestHolder("reality_js_native_completion_qa") @PrefixGameTestTemplate(false)
public final class ExternalNativeCompletionJavaScriptGameTests {
    private static ExternalPhysicalJavaScriptGameTests.Fixture active;
    private static final List<Object> listeners=new ArrayList<>();
    private static final List<ItemEntity> drops=new ArrayList<>();
    private static final List<BlockPos> blocks=new ArrayList<>();
    private static int mode;
    @AfterBatch(batch="js_native_completion") public static void cleanup(net.minecraft.server.level.ServerLevel level){
        listeners.forEach(NeoForge.EVENT_BUS::unregister);listeners.clear();
        drops.forEach(ItemEntity::discard);drops.clear();
        blocks.forEach(pos->level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState()));blocks.clear();
        if(active!=null)active.close();active=null;
    }
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private static JsonObject document(String event,boolean fragile,boolean fail,boolean code){
        var d=ExternalPhysicalJavaScriptGameTests.document(fail?"actor.add('physical:score', 2); throw Error('native completion failure');":"actor.add('physical:score', 2); world.add('physical:world', 3); self.add('physical:charge', -1);");
        var b=board(d);b.addProperty("id","completion-"+event);var nodes=b.getAsJsonArray("nodes");var edges=b.getAsJsonArray("edges");
        var t=nodes.get(1).getAsJsonObject();t.addProperty("type","trigger");t.addProperty("event",event);t.remove("ability");t.remove("parentId");t.remove("params");edges.get(0).getAsJsonObject().remove("mount");
        if(!code){nodes.remove(3);edges.remove(2);}
        nodes.add(JsonParser.parseString("{\"id\":\"own-output\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"self\",\"ref\":\"physical:charge\",\"value\":2}"));
        edges.add(JsonParser.parseString("{\"from\":\"use\",\"to\":\"own-output\",\"port\":\"next\"}"));
        if(event.equals("place")){
            nodes.add(JsonParser.parseString("{\"id\":\"place\",\"type\":\"function\",\"ability\":\"place\",\"parentId\":\"root\",\"enabled\":true,\"params\":{}}"));
            nodes.add(JsonParser.parseString("{\"id\":\"block\",\"type\":\"object\",\"kind\":\"block\",\"props\":{\"appearance\":\"minecraft:stone\"}}"));
            edges.add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"place\",\"port\":\"next\",\"mount\":true}"));
            edges.add(JsonParser.parseString("{\"from\":\"place\",\"to\":\"block\",\"port\":\"next\"}"));
        }
        if(fragile){
            nodes.add(JsonParser.parseString("{\"id\":\"wear\",\"type\":\"function\",\"ability\":\"durability\",\"parentId\":\"root\",\"enabled\":true,\"params\":{\"durability\":1,\"breakCost\":1,\"attackCost\":1}}"));
            edges.add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"wear\",\"port\":\"next\",\"mount\":true}"));
        }
        return d;
    }
    private static double self(ExternalPhysicalJavaScriptGameTests.Fixture f,ItemStack item){return item.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.EMPTY).getUnsafe().getCompound("reality:variables").getDouble("physical:charge");}
    private static BlockPos position(ExternalPhysicalJavaScriptGameTests.Fixture f){
        var pos=f.h.absolutePos(new BlockPos(2+blocks.size()*2,2,2));blocks.add(pos);blocks.add(pos.below());
        f.h.getLevel().setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());f.a.setPos(pos.getX()+4,pos.getY()+1,pos.getZ()+4);return pos;
    }
    private static boolean place(ExternalPhysicalJavaScriptGameTests.Fixture f,BlockPos pos){return f.a.getMainHandItem().useOn(new UseOnContext(f.a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction();}
    private static void publish(ExternalPhysicalJavaScriptGameTests.Fixture f,String event,boolean fragile,boolean fail,boolean code,ExternalPhysicalJavaScriptGameTests.Step next){
        f.a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        f.await(ExternalContentDelivery.publishAsync(f.a,document(event,fragile,fail,code),"completion-"+event,true,()->true),()->{f.reset();next.run();});
    }
    @GameTest(template="empty",batch="js_native_completion",timeoutTicks=200000)
    public static void completion_code_uses_native_commit_and_real_item_or_consumption_receipt(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;mode=0;
        Consumer<BlockEvent.EntityPlaceEvent> protectPlace=e->{if(e.getEntity()==f.a&&mode==1)e.setCanceled(true);};
        Consumer<BlockEvent.BreakEvent> protectBreak=e->{if(e.getPlayer()==f.a&&mode==1)e.setCanceled(true);};
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,protectPlace);listeners.add(protectPlace);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,protectBreak);listeners.add(protectBreak);
        f.step(()->publish(f,"place",false,false,true,()->{
            f.a.setGameMode(GameType.CREATIVE);var pos=position(f);mode=1;
            check(!place(f,pos)&&f.pending()==0&&f.score(f.a)==10,"late placement cancellation has no code or ordinary output");mode=0;
            var original=f.a.getMainHandItem();check(place(f,pos)&&f.pending()>0,"actual retained-item placement starts code");
            f.until(()->f.pending()==0,()->{
                check(f.score(f.a)==13&&f.world()==23&&self(f,original)==6,"retained placement commits to the real hand item");
                publish(f,"place",false,false,true,()->{
                    f.a.setGameMode(GameType.SURVIVAL);var consumed=f.a.getMainHandItem();var at=position(f);
                    var replacement=BlueprintItem.create(BlueprintItem.definition(consumed,h.getLevel()).orElseThrow());
                    check(place(f,at)&&consumed.isEmpty()&&f.pending()>0,"survival placement has verified final consumption");
                    f.a.setItemInHand(InteractionHand.MAIN_HAND,replacement);
                    f.until(()->f.pending()==0,()->{
                        check(f.score(f.a)==13&&f.world()==23&&self(f,replacement)==5,"consumed placement keeps actor/world, never borrows replacement; actor="+f.score(f.a)+",world="+f.world());
                        publish(f,"break",false,false,true,()->{
                            var mine=position(f);h.getLevel().setBlockAndUpdate(mine,Blocks.STONE.defaultBlockState());mode=1;
                            check(!f.a.gameMode.destroyBlock(mine)&&f.pending()==0,"late break cancellation has no output");mode=0;
                            var tool=f.a.getMainHandItem();check(f.a.gameMode.destroyBlock(mine)&&f.pending()>0,"actual removal starts code");
                            f.until(()->f.pending()==0,()->{
                                check(f.score(f.a)==13&&f.world()==23&&self(f,tool)==6,"mining self writes the original tool, not before-copy");
                                brokenTool(f,false,true,()->brokenTool(f,true,true,()->brokenTool(f,false,false,()->dropCases(f))));
                            });
                        });
                    });
                });
            });
        }));
    }
    private static void brokenTool(ExternalPhysicalJavaScriptGameTests.Fixture f,boolean fail,boolean code,ExternalPhysicalJavaScriptGameTests.Step next){
        publish(f,"break",true,fail,code,()->{
            var pos=position(f);f.h.getLevel().setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());var original=f.a.getMainHandItem();
            var replacement=BlueprintItem.create(BlueprintItem.definition(original,f.h.getLevel()).orElseThrow());
            check(f.a.gameMode.destroyBlock(pos)&&original.isEmpty(),"native mining really exhausted this tool");
            f.a.setItemInHand(InteractionHand.MAIN_HAND,replacement);
            f.until(()->f.pending()==0,()->{
                check(f.score(f.a)==(fail?10:code?13:11)&&f.world()==(!fail&&code?23:20)&&self(f,replacement)==5,"broken tool cannot borrow replacement; failure has no half-output; actor="+f.score(f.a)+",world="+f.world());next.run();
            });
        });
    }
    private static void dropCases(ExternalPhysicalJavaScriptGameTests.Fixture f){
        Consumer<ItemTossEvent> protect=e->{if(e.getPlayer()==f.a&&mode==1)e.setCanceled(true);};
        Consumer<EntityJoinLevelEvent> join=e->{if(e.getEntity() instanceof ItemEntity item&&BlueprintItem.id(item.getItem()).isPresent()){drops.add(item);if(mode==2)e.setCanceled(true);}};
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,protect);listeners.add(protect);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,join);listeners.add(join);
        publish(f,"drop",false,false,true,()->{
            var definition=BlueprintItem.definition(f.a.getMainHandItem(),f.h.getLevel()).orElseThrow();
            mode=1;check(!f.a.drop(true)&&f.pending()==0&&f.score(f.a)==10,"late toss cancellation cannot start code");
            f.a.setItemInHand(InteractionHand.MAIN_HAND,BlueprintItem.create(definition));mode=2;f.a.drop(true);
            check(f.pending()==0&&f.score(f.a)==10,"canceled actual world insertion cannot start code");
            f.a.setItemInHand(InteractionHand.MAIN_HAND,BlueprintItem.create(definition));mode=0;
            check(f.a.drop(true)&&f.pending()>0,"committed native toss starts code");var dropped=drops.getLast();dropped.setNoGravity(true);dropped.setDeltaMovement(Vec3.ZERO);
            f.until(()->f.pending()==0,()->{
                check(f.score(f.a)==13&&f.world()==23&&self(f,dropped.getItem())==6,"drop retains real initiator and ground original");
                f.reset();f.a.setItemInHand(InteractionHand.MAIN_HAND,BlueprintItem.create(definition));check(f.a.drop(true)&&f.pending()>0,"second native toss starts code");
                var removed=drops.getLast();removed.discard();
                f.until(()->f.pending()==0,()->{
                    check(f.score(f.a)==10&&f.world()==20,"destroyed ground source during worker rejects the whole immediate batch");
                    missingImmediate(f);
                });
            });
        });
    }
    private static void missingImmediate(ExternalPhysicalJavaScriptGameTests.Fixture f){
        f.a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        f.await(f.publish("actor.add('physical:score', 2); world.add('physical:world', 3);",true,()->true),()->{
            f.reset();f.use();check(f.pending()>0,"ordinary immediate source started");f.a.getMainHandItem().shrink(1);
            f.until(()->f.pending()==0,()->{
                check(f.score(f.a)==10&&f.world()==20,"unconfirmed disappearance is not a native completion receipt");
                RealityMod.LOGGER.info("JS_NATIVE_COMPLETION_PASS placement/break cancellation, retained originals, final consumption, plain/script ghost isolation, committed drop and canceled join, missing-source rejection");
                cleanup(f.h.getLevel());f.h.succeed();
            });
        });
    }
    private ExternalNativeCompletionJavaScriptGameTests(){}
}
