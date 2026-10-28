package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.JsonParser;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.util.UUID;

@GameTestHolder("reality_actions_qa") @PrefixGameTestTemplate(false)
public final class PlayerActionsGameTests {
    private static void check(boolean condition,String message){if(!condition)throw new GameTestAssertException(message);}
    @GameTest(template="empty",batch="player_actions",timeoutTicks=80)
    public static void published_subcards_gate_native_actions_and_recover(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(GameType.SURVIVAL);var offline=ExternalEditorGameTests.onlineForTest(server,actor);
        try{
            ExternalRuleService.start(server,data.resolve("actions-"+UUID.randomUUID()));
            var draft=JsonParser.parseString("""
              {"privateContent":{"studio":{"variables":[{"id":"actionsqa:skill","name":"能力","domain":"player","initial":0}],"canvas":{"boards":[{
              "id":"actions","name":"同挂行为","enabled":true,"nodes":[
              {"id":"root","type":"object","kind":"player","props":{}},
              {"id":"gate","type":"check","priority":10,"mode":"all","conditions":[{"source":"actor","ref":"actionsqa:skill","op":"<","right":"number","value":20}]}],
              "edges":[{"from":"root","to":"gate","port":"next"}]}]}}}}
              """).getAsJsonObject();
            var board=draft.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            for(String action:java.util.List.of("move","jump","use_item","place_block")){
                var n=new com.google.gson.JsonObject();n.addProperty("id",action);n.addProperty("type","effect");n.addProperty("effect","behavior");n.addProperty("target","actor");n.addProperty("behaviorAction",action);n.addProperty("behaviorDecision","deny");if(!action.equals("move"))n.addProperty("effectHostId","move");board.getAsJsonArray("nodes").add(n);
                var e=new com.google.gson.JsonObject();e.addProperty("from","gate");e.addProperty("to",action);e.addProperty("port","yes");board.getAsJsonArray("edges").add(e);
            }
            ExternalRuleService.publish(actor,draft,"actions");var id=VariableId.parse("actionsqa:skill");var def=mod.getPlayerStateManager().getVariableRegistry().find(id).orElseThrow();var state=mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());state.set(def,0);
            var at=h.absoluteVec(new Vec3(1.5,4,1.5));actor.setPos(at);actor.setDeltaMovement(Vec3.ZERO);actor.setOnGround(true);actor.jumpFromGround();check(actor.getDeltaMovement().y==0,"native ground jump denied");
            actor.move(MoverType.SELF,new Vec3(1,-.1,0));check(Math.abs(actor.getX()-at.x)<1e-6&&actor.getY()<at.y,"horizontal movement denied while gravity remains");
            actor.move(MoverType.PISTON,new Vec3(.1,0,0));check(actor.getX()>at.x,"piston displacement is not voluntary movement");
            var egg=new ItemStack(Items.EGG,3);actor.setItemInHand(InteractionHand.MAIN_HAND,egg);check(egg.use(level,actor,InteractionHand.MAIN_HAND).getResult()==net.minecraft.world.InteractionResult.FAIL&&egg.getCount()==3,"denied native throw does not consume or spawn");
            var pos=h.absolutePos(new BlockPos(1,1,1));level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());var dirt=new ItemStack(Items.DIRT,3);actor.setItemInHand(InteractionHand.MAIN_HAND,dirt);actor.setPos(at.add(2,0,0));
            var hit=new BlockHitResult(Vec3.atCenterOf(pos).add(0,.5,0),Direction.UP,pos,false);var placement=new BlockPlaceContext(actor,InteractionHand.MAIN_HAND,dirt,hit);
            check(((BlockItem)Items.DIRT).place(placement)==net.minecraft.world.InteractionResult.FAIL&&level.getBlockState(pos.above()).isAir()&&dirt.getCount()==3,"placement permission works independently of use gate");
            var bow=new ItemStack(Items.BOW);actor.setItemInHand(InteractionHand.MAIN_HAND,bow);actor.startUsingItem(InteractionHand.MAIN_HAND);check(!actor.isUsingItem(),"continuous use cannot start");
            state.set(def,50);actor.startUsingItem(InteractionHand.MAIN_HAND);check(actor.isUsingItem(),"use immediately recovers with current value");state.set(def,0);actor.stepUse();check(!actor.isUsingItem(),"value change interrupts an in-progress use");
            // Real packet listener, not FakePlayer's no-op network handler.
            actor.setPos(at);actor.setOnGround(true);actor.setDeltaMovement(Vec3.ZERO);level.addNewPlayer(actor);
            var packets=new net.minecraft.server.network.ServerGamePacketListenerImpl(server,actor.connection.getConnection(),actor,net.minecraft.server.network.CommonListenerCookie.createInitial(actor.getGameProfile(),false)){
                @Override public void send(net.minecraft.network.protocol.Packet<?> packet){}
            };
            packets.handleMovePlayer(new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.PosRot(at.x+1,at.y,at.z,35,10,true));
            check(Math.abs(actor.getX()-at.x)<1e-6&&actor.getYRot()==35,"forged horizontal packet denied without locking camera");
            var awaiting=net.minecraft.server.network.ServerGamePacketListenerImpl.class.getDeclaredField("awaitingPositionFromClient");awaiting.setAccessible(true);awaiting.set(packets,null);
            actor.setOnGround(true);actor.setDeltaMovement(Vec3.ZERO);packets.handleMovePlayer(new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.Pos(at.x,at.y+.42,at.z,false));
            check(Math.abs(actor.getY()-at.y)<1e-6,"forged ground jump packet denied");
            state.set(def,50);actor.setPos(at);actor.setDeltaMovement(Vec3.ZERO);actor.jumpFromGround();check(actor.getDeltaMovement().y>0,"ground jump recovers without stored flags");
            actor.move(MoverType.SELF,new Vec3(.25,0,0));check(actor.getX()>at.x,"movement recovers");
            actor.setPos(at.add(2,0,0));actor.setItemInHand(InteractionHand.MAIN_HAND,dirt);check(((BlockItem)Items.DIRT).place(new BlockPlaceContext(actor,InteractionHand.MAIN_HAND,dirt,hit)).consumesAction()&&level.getBlockState(pos.above()).is(Blocks.DIRT),"native placement recovers");
            PlayerBehaviorEvents.syncContactState(actor);check(((PlayerContactState)(Object)actor).reality$contactPolicy().allows(com.reality.core.creator.player.CanvasPlayerBehavior.Action.MOVE,"",null),"resolved native metadata recovers without private values");
            RealityMod.LOGGER.info("PLAYER_ACTIONS_PASS published homogeneous subcards; native move/jump/use/place, interrupted use, packet gates, camera/gravity/piston preservation and current-value recovery");h.succeed();
        }catch(RuntimeException error){RealityMod.LOGGER.error("PLAYER_ACTIONS_QA_FAILED",error);throw error;}
        finally{actor.discard();offline.run();ExternalRuleService.start(server,data);}
    }
    @GameTest(template="empty",batch="player_actions_outputs",timeoutTicks=80)
    public static void homogeneous_outputs_and_forbidden_item_interaction(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;var offline=ExternalEditorGameTests.onlineForTest(server,actor);
        try{
            CreatorWorkbenchService.start(server,data.resolve("action-outputs-"+UUID.randomUUID()));
            var draft=JsonParser.parseString("""
              {"privateContent":{"studio":{"variables":[
                {"id":"actionsqa:skill","domain":"player","initial":0},
                {"id":"actionsqa:personal","domain":"player","initial":10},
                {"id":"actionsqa:local","domain":"world","initial":0},
                {"id":"actionsqa:global","domain":"world","initial":0}],"canvas":{"boards":[
              {"id":"item","name":"同类子项物品","nodes":[
                {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}},
                {"id":"trigger","type":"trigger","event":"interact"},
                {"id":"delta","type":"effect","effect":"add","target":"world","ref":"actionsqa:local","value":1},
                {"id":"set","type":"effect","effect":"set","target":"actor","ref":"actionsqa:personal","value":7,"effectHostId":"delta"},
                {"id":"strength","type":"effect","effect":"status","target":"actor","text":"minecraft:strength","value":1,"duration":100,"enabled":true},
                {"id":"hunger","type":"effect","effect":"status","target":"actor","text":"minecraft:hunger","value":2,"duration":100,"enabled":true,"effectHostId":"strength"}],
                "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"delta","port":"next"},{"from":"trigger","to":"set","port":"next"},{"from":"trigger","to":"strength","port":"next"},{"from":"trigger","to":"hunger","port":"next"}]},
              {"id":"global","name":"实际互动","nodes":[
                {"id":"root","type":"object","kind":"player","props":{}},
                {"id":"trigger","type":"trigger","event":"interact"},
                {"id":"delta","type":"effect","effect":"add","target":"world","ref":"actionsqa:global","value":1}],
                "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"delta","port":"next"}]},
              {"id":"behavior","name":"物品使用权限","nodes":[
                {"id":"root","type":"object","kind":"player","props":{}},
                {"id":"check","type":"check","priority":10,"mode":"all","conditions":[{"source":"actor","ref":"actionsqa:skill","op":"<","right":"number","value":20}]},
                {"id":"deny","type":"effect","effect":"behavior","target":"actor","behaviorAction":"use_item","behaviorDecision":"deny"}],
                "edges":[{"from":"root","to":"check","port":"next"},{"from":"check","to":"deny","port":"yes"}]}]}}}}
              """).getAsJsonObject();
            ExternalRuleService.publish(actor,draft,"global");ExternalRuleService.publish(actor,draft,"behavior");ExternalContentDelivery.give(actor,draft,"item");
            var player=mod.getHolderBridge().ofPlayer(actor);var world=mod.getHolderBridge().ofLevel(level);
            var skill=VariableId.parse("actionsqa:skill");var personal=VariableId.parse("actionsqa:personal");var local=VariableId.parse("actionsqa:local");var global=VariableId.parse("actionsqa:global");
            player.set(skill,0);player.set(personal,10);world.set(local,0);world.set(global,0);
            var stack=actor.getMainHandItem();var pos=h.absolutePos(new BlockPos(1,1,1));check(!stack.isEmpty(),"published item given");
            com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.blockInteraction(level,actor,stack,pos,"denied-local");
            check(world.get(global)==1&&world.get(local)==0&&player.get(personal)==10,"successful block interaction preserves global event without forbidden held-item outputs");
            check(!actor.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&!actor.hasEffect(net.minecraft.world.effect.MobEffects.HUNGER),"forbidden item cannot grant statuses");
            player.set(skill,50);com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.blockInteraction(level,actor,stack,pos,"allowed-local");
            check(world.get(global)==2&&world.get(local)==1&&player.get(personal)==7,"published numeric subitems each execute once on their own role and variable");
            var strength=actor.getEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST);var hunger=actor.getEffect(net.minecraft.world.effect.MobEffects.HUNGER);
            check(strength!=null&&strength.getAmplifier()==0&&hunger!=null&&hunger.getAmplifier()==1,"published status subitems retain independent effect IDs and levels");
            RealityMod.LOGGER.info("HOMOGENEOUS_OUTPUTS_PASS published numeric and status subcards; forbidden item local effects skipped; genuine global interaction preserved");h.succeed();
        }finally{actor.discard();offline.run();CreatorWorkbenchService.start(server,data);}
    }
    @GameTest(template="empty",batch="player_actions_expanded",timeoutTicks=80)
    public static void consumption_drop_interaction_and_stance(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(GameType.SURVIVAL);var offline=ExternalEditorGameTests.onlineForTest(server,actor);
        try{
            CreatorWorkbenchService.start(server,data.resolve("actions-expanded-"+UUID.randomUUID()));
            var state=mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
            publishActions(actor,"eat_item");
            var def=mod.getPlayerStateManager().getVariableRegistry().find(VariableId.parse("actionsqa:skill")).orElseThrow();state.set(def,0);
            actor.setPos(h.absoluteVec(new Vec3(1.5,3,1.5)));actor.getFoodData().setFoodLevel(10);
            var apple=new ItemStack(Items.APPLE,4);actor.setItemInHand(InteractionHand.MAIN_HAND,apple);
            check(apple.use(level,actor,InteractionHand.MAIN_HAND).getResult()==net.minecraft.world.InteractionResult.FAIL&&!actor.isUsingItem()&&apple.getCount()==4,"eating denied before animation and consumption");
            var block=h.absolutePos(new BlockPos(1,1,1));level.setBlockAndUpdate(block,Blocks.CHEST.defaultBlockState());
            var vote=net.neoforged.neoforge.common.CommonHooks.onRightClickBlock(actor,InteractionHand.MAIN_HAND,block,new BlockHitResult(Vec3.atCenterOf(block),Direction.UP,block,false));
            check(!vote.isCanceled()&&vote.getUseBlock()!=net.neoforged.neoforge.common.util.TriState.FALSE,"holding forbidden food still permits block interaction");
            var milk=new ItemStack(Items.MILK_BUCKET);actor.setItemInHand(InteractionHand.MAIN_HAND,milk);
            check(milk.use(level,actor,InteractionHand.MAIN_HAND).getResult().consumesAction()&&actor.isUsingItem(),"eat gate does not block drinking");actor.stopUsingItem();
            publishActions(actor,"drink_item");
            check(milk.use(level,actor,InteractionHand.MAIN_HAND).getResult()==net.minecraft.world.InteractionResult.FAIL&&!actor.isUsingItem(),"drink gate independently blocks milk");
            actor.setItemInHand(InteractionHand.MAIN_HAND,apple);apple.use(level,actor,InteractionHand.MAIN_HAND);check(actor.isUsingItem(),"drink gate does not block eating");
            publishActions(actor,"eat_item");actor.finishUse();
            check(!actor.isUsingItem()&&apple.getCount()==4&&actor.getFoodData().getFoodLevel()==10,"last-moment denial prevents completion and food mutation");
            state.set(def,50);apple.use(level,actor,InteractionHand.MAIN_HAND);actor.finishUse();check(apple.getCount()==3&&actor.getFoodData().getFoodLevel()>10,"eating recovers without a stored grant");

            state.set(def,0);publishActions(actor,"drop_item","interact_block","interact_entity","attack_entity","sprint","sneak");
            actor.setItemInHand(InteractionHand.MAIN_HAND,apple);
            check(!actor.drop(false)&&!actor.drop(true)&&apple.getCount()==3,"Q and Ctrl+Q do not remove denied stacks");
            actor.inventoryMenu.clicked(36,0,net.minecraft.world.inventory.ClickType.THROW,actor);
            actor.inventoryMenu.clicked(36,1,net.minecraft.world.inventory.ClickType.THROW,actor);
            check(actor.getInventory().getSelected()==apple&&apple.getCount()==3,"menu slot throws preserve the original stack");
            var cursor=new ItemStack(Items.DIAMOND,7);actor.inventoryMenu.setCarried(cursor);
            actor.inventoryMenu.clicked(-999,0,net.minecraft.world.inventory.ClickType.PICKUP,actor);
            actor.inventoryMenu.clicked(-999,1,net.minecraft.world.inventory.ClickType.PICKUP,actor);
            check(actor.inventoryMenu.getCarried()==cursor&&cursor.getCount()==7,"cursor throws preserve all items");
            actor.inventoryMenu.setCarried(ItemStack.EMPTY);
            vote=net.neoforged.neoforge.common.CommonHooks.onRightClickBlock(actor,InteractionHand.MAIN_HAND,block,new BlockHitResult(Vec3.atCenterOf(block),Direction.UP,block,false));
            check(vote.isCanceled()&&PlayerContacts.canUseBlock(actor,level,block,true),"right-click gate does not forbid block selection or breaking");
            var sheep=new net.minecraft.world.entity.animal.Sheep(net.minecraft.world.entity.EntityType.SHEEP,level);sheep.setPos(actor.position().add(1,0,0));
            actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            check(net.neoforged.neoforge.common.CommonHooks.onInteractEntity(actor,sheep,InteractionHand.MAIN_HAND)==net.minecraft.world.InteractionResult.FAIL,"empty-hand entity interaction denied");
            check(net.neoforged.neoforge.common.CommonHooks.onInteractEntityAt(actor,sheep,new Vec3(0,0,0),InteractionHand.MAIN_HAND)==net.minecraft.world.InteractionResult.FAIL,"specific entity interaction denied");
            float health=sheep.getHealth();actor.attack(sheep);check(sheep.getHealth()==health&&!PlayerContacts.canAttack(actor,sheep),"entity attack blocked before contact");
            var arrow=new net.minecraft.world.entity.projectile.Arrow(level,actor,new ItemStack(Items.ARROW),null);
            var hit=net.minecraft.world.entity.projectile.Projectile.class.getDeclaredMethod("canHitEntity",net.minecraft.world.entity.Entity.class);hit.setAccessible(true);
            check(!(boolean)hit.invoke(arrow,sheep),"native projectile does not collide with forbidden entity");
            actor.setSprinting(true);actor.setShiftKeyDown(true);check(!actor.isSprinting()&&!actor.isShiftKeyDown(),"native stance setters enforce restrictions");
            PlayerBehaviorEvents.syncContactState(actor);
            var policy=PlayerBehaviorPolicy.fromTag(((PlayerContactState)(Object)actor).reality$contactPolicy().toTag());
            check(!policy.allows(com.reality.core.creator.player.CanvasPlayerBehavior.Action.DROP_ITEM,"minecraft:apple",null)&&!policy.allows(com.reality.core.creator.player.CanvasPlayerBehavior.Action.SPRINT,"",null),"new permission bits survive metadata round trip");
            state.set(def,50);actor.setItemInHand(InteractionHand.MAIN_HAND,apple);check(actor.drop(false)&&apple.getCount()==2,"drop recovers and removes exactly one");
            check(PlayerActions.canInteract(actor,sheep)&&PlayerActions.canInteractBlock(actor,level,block)&&PlayerContacts.canAttack(actor,sheep),"all target actions recover");
            actor.setSprinting(true);actor.setShiftKeyDown(true);check(actor.isSprinting()&&actor.isShiftKeyDown(),"stances recover");
            state.set(def,0);PlayerBehaviorEvents.tick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(actor));
            check(!actor.isSprinting()&&!actor.isShiftKeyDown(),"changed values revoke active stances");
            RealityMod.LOGGER.info("EXPANDED_PLAYER_ACTIONS_PASS native eat/drink isolation; finish denial; Q/menu/cursor drops preserve stacks; block/entity interaction; attack/projectile contact; sprint/sneak; metadata and recovery");h.succeed();
        }finally{actor.stopUsingItem();actor.discard();offline.run();CreatorWorkbenchService.start(server,data);}
    }
    private static void publishActions(ExternalEditorGameTests.Actor actor,String... actions)throws Exception{
        var draft=JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[{"id":"actionsqa:skill","name":"能力","domain":"player","initial":0}],"canvas":{"boards":[{
            "id":"expanded","name":"动作列表","nodes":[{"id":"root","type":"object","kind":"player","props":{}},
            {"id":"gate","type":"check","priority":10,"mode":"all","conditions":[{"source":"actor","ref":"actionsqa:skill","op":"<","right":"number","value":20}]}],
            "edges":[{"from":"root","to":"gate","port":"next"}]}]}}}}
            """).getAsJsonObject();
        var board=draft.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        for(String action:actions){
            var node=new com.google.gson.JsonObject();node.addProperty("id",action);node.addProperty("type","effect");node.addProperty("effect","behavior");node.addProperty("target","actor");node.addProperty("behaviorAction",action);node.addProperty("behaviorDecision","deny");board.getAsJsonArray("nodes").add(node);
            var edge=new com.google.gson.JsonObject();edge.addProperty("from","gate");edge.addProperty("to",action);edge.addProperty("port","yes");board.getAsJsonArray("edges").add(edge);
        }
        ExternalRuleService.publish(actor,draft,"expanded");
    }
    private PlayerActionsGameTests(){}
}
