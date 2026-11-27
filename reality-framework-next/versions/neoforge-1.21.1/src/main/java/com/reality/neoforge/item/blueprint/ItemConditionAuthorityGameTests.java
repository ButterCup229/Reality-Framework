package com.reality.neoforge.item.blueprint;

import com.google.gson.JsonObject;
import com.reality.core.creator.graph.StudioCondition;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.variables.ExternalVariableService;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.gametest.*;
import java.util.ArrayList;

@GameTestHolder("reality_item_authority_qa") @PrefixGameTestTemplate(false)
public final class ItemConditionAuthorityGameTests {
    @GameTest(template="empty",timeoutTicks=80)
    public static void condition_uses_the_server_held_item_and_rejects_ordinary_editor_writes(GameTestHelper h){
        var player=new ExternalEditorGameTests.Actor(h.getLevel());
        try{
            player.admin=false;player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            var gate=StudioCondition.compare(StudioDataInput.variable(VariableDomain.ITEM,"example:clearance"),
                    ComparisonOperator.GREATER_THAN_OR_EQUAL,StudioDataInput.constant(10));
            var first=clearance(2);var second=clearance(10);
            player.setItemInHand(InteractionHand.MAIN_HAND,first);player.getInventory().setItem(5,second);
            var localCopy=first.copy();localCopy.set(DataComponents.CUSTOM_DATA,second.get(DataComponents.CUSTOM_DATA));
            h.assertTrue(gate.evaluate(new BlueprintContext(localCopy,h.getLevel(),player),new ArrayList<>())
                    ==StudioCondition.Verdict.YES,"the detached copy really does show clearance ten");
            h.assertTrue(gate.evaluate(new BlueprintContext(player.getMainHandItem(),h.getLevel(),player),new ArrayList<>())
                    ==StudioCondition.Verdict.NO,"a detached display copy and another inventory slot cannot satisfy the held-item condition");
            boolean denied=false;
            try{ExternalVariableService.execute(player,new JsonObject(),new JsonObject());}
            catch(IllegalStateException expected){denied="需要创作权限".equals(expected.getMessage());}
            h.assertTrue(denied,"ordinary players cannot open the variable editing endpoint");
            player.setItemInHand(InteractionHand.MAIN_HAND,second);
            h.assertTrue(gate.evaluate(new BlueprintContext(player.getMainHandItem(),h.getLevel(),player),new ArrayList<>())
                    ==StudioCondition.Verdict.YES,"equipping the server-side item with clearance ten satisfies the condition");
            com.reality.neoforge.RealityMod.LOGGER.info("ITEM_CONDITION_AUTHORITY_PASS held 2; displayed 10; server denied; editor denied; equipped 10 allowed");
            h.succeed();
        }finally{player.discard();}
    }
    private static ItemStack clearance(int value){
        var state=new CompoundTag();state.putDouble("example:clearance",value);
        var tag=new CompoundTag();tag.put("reality:variables",state);
        var stack=new ItemStack(Items.PAPER);stack.set(DataComponents.CUSTOM_DATA,CustomData.of(tag));return stack;
    }
}
