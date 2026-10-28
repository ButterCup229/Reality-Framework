package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import com.reality.core.id.VariableId;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;

/** Opt-in isolated browser/client integration fixture; excluded from the release JAR. */
public final class ExternalJavaScriptEditorSmoke {
    private static final VariableId SCORE=VariableId.parse("jsbrowser:score"),WORLD=VariableId.parse("jsbrowser:world"),OWN=VariableId.parse("instancebrowser:own");
    private static final BlockPos BLOCK=new BlockPos(500,64,492),SIBLING=BLOCK.east();
    private static volatile Throwable failure;private static volatile boolean queued,placed,aimed;
    private static int stage,instanceStage,aimTicks;private static long stableAt;private static boolean fixture,announced;
    public static void tick(Minecraft mc){
        if(!mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals("run-external-canvas-smoke"))throw new AssertionError("Unsafe JS QA directory");
        if(failure!=null)throw new AssertionError("JavaScript/instance browser QA failed",failure);
        if(placed){mc.player.setYRot(0);mc.player.setXRot(35);
            var visual=com.reality.neoforge.client.render.block.ClientBlueprintBlocks.visual(BLOCK);
            var sibling=com.reality.neoforge.client.render.block.ClientBlueprintBlocks.visual(SIBLING);
            if(visual!=null&&sibling!=null){
                var hit=mc.player.pick(mc.player.blockInteractionRange(),1,false);
                if(hit instanceof net.minecraft.world.phys.BlockHitResult blockHit&&blockHit.getBlockPos().equals(BLOCK)){if(++aimTicks>=5)aimed=true;}else aimTicks=0;
                if(!sibling.is(net.minecraft.world.level.block.Blocks.STONE))throw new AssertionError("instance edit changed sibling template appearance");
                if(instanceStage==0&&visual.is(net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK)){instanceStage=1;RealityMod.LOGGER.info("EXTERNAL_INSTANCE_BROWSER_OVERRIDE_PASS edited instance diamond, same-template sibling stone, actual client packets");}
                else if(instanceStage==1&&visual.is(net.minecraft.world.level.block.Blocks.STONE)){instanceStage=2;RealityMod.LOGGER.info("EXTERNAL_INSTANCE_BROWSER_RESTORE_PASS restored latest template with independent client cache invalidation");}
            }
        }
        if(queued||mc.level.getGameTime()%5!=0)return;queued=true;
        mc.getSingleplayerServer().execute(()->{try{
            var server=mc.getSingleplayerServer();var player=server.getPlayerList().getPlayerByName("CanvasQA");
            var bridge=RealityMod.getInstance().getHolderBridge();var actor=bridge.ofPlayer(player);var world=bridge.ofLevel(server.overworld());
            if(!fixture){fixture=true;
                // Only this harness's named rules and variables are reset, never general author content.
                for(var raw:ExternalRuleService.rows()){var row=raw.getAsJsonObject();if(row.get("name").getAsString().equals("高级卡浏览器联调"))ExternalRuleService.setEnabled(row.get("id").getAsString(),false);}
                actor.removeExplicit(SCORE);world.removeExplicit(WORLD);
            }
            if(stage==0&&actor.getRaw(SCORE).orElse(-1)==10&&world.getRaw(WORLD).orElse(-1)==20){
                var item=new ItemEntity(player.level(),player.getX(),player.getY(),player.getZ(),new ItemStack(Items.DIAMOND));item.setNoPickUpDelay();player.serverLevel().addFreshEntity(item);stage=1;
            }else if(stage==1&&actor.getRaw(SCORE).orElse(-1)==13&&world.getRaw(WORLD).orElse(-1)==23){stage=2;stableAt=server.overworld().getGameTime()+30;}
            else if(stage==2){if(actor.get(SCORE)!=13||world.get(WORLD)!=23)throw new AssertionError("pickup script must not repeat without another real pickup");if(server.overworld().getGameTime()>=stableAt){stage=3;RealityMod.LOGGER.info("EXTERNAL_JAVASCRIPT_BROWSER_GAME_PASS real item pickup, isolated helper, static plus actor/world atomic output, client sync and no repeated effects");}}
            if(!placed){var stack=player.getMainHandItem();var item=BlueprintItem.definition(stack,player.level()).orElse(null);
                if(item!=null&&item.placements().values().stream().anyMatch(flow->flow.initialValues().containsKey(OWN.toString()))){
                    var flow=item.placements().values().stream().filter(f->f.initialValues().containsKey(OWN.toString())).findFirst().orElseThrow();
                    for(var pos:java.util.List.of(BLOCK,SIBLING)){player.level().setBlockAndUpdate(pos,BlueprintBlocks.BLOCK.get().defaultBlockState());var block=(BlueprintBlockEntity)player.level().getBlockEntity(pos);block.initialize(item,flow,stack);block.set(OWN,19);player.level().sendBlockUpdated(pos,player.level().getBlockState(pos),player.level().getBlockState(pos),3);}
                    player.teleportTo(500.5,64,490.5);player.setYRot(0);player.setXRot(35);placed=true;
                }
            }else for(var pos:java.util.List.of(BLOCK,SIBLING)){
                if(!(player.level().getBlockEntity(pos) instanceof BlueprintBlockEntity block)||block.get(OWN)!=19)throw new AssertionError("instance edit must preserve physical values for both objects");
            }
            if(placed&&aimed&&!announced&&player.pick(player.blockInteractionRange(),1,false) instanceof net.minecraft.world.phys.BlockHitResult hit&&hit.getBlockPos().equals(BLOCK)){
                announced=true;RealityMod.LOGGER.info("EXTERNAL_INSTANCE_BROWSER_READY two real instances, client block packets and actual server crosshair agree");
            }
        }catch(Throwable error){failure=error;}finally{queued=false;}});
    }
    private ExternalJavaScriptEditorSmoke(){}
}
