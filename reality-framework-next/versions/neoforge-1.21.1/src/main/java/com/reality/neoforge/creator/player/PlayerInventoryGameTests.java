package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.JsonParser;
import com.reality.core.creator.player.CanvasPlayerInventory;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_inventory_qa") @PrefixGameTestTemplate(false)
public final class PlayerInventoryGameTests {
    private static void check(boolean yes,String message){if(!yes)throw new GameTestAssertException(message);}
    private static CanvasPlayerInventory.Selection bank(String id){return new CanvasPlayerInventory.Selection(id,CanvasPlayerInventory.Death.VANILLA);}
    @GameTest(template="empty",batch="inventory",timeoutTicks=80)
    public static void native_stacks_death_scopes_restart_and_current_conditions(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("inventory-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);
        var restored=new ExternalEditorGameTests.Actor(level);var respawn=new ExternalEditorGameTests.Actor(level);
        var fault=new ExternalEditorGameTests.Actor(level);var faultRespawn=new ExternalEditorGameTests.Actor(level);
        var offline=ExternalEditorGameTests.onlineForTest(server,a,b);
        boolean keep=level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);var drops=new ArrayList<ItemEntity>();
        try{
            ExternalRuleService.start(server,isolated);
            var sword=new ItemStack(Items.DIAMOND_SWORD);sword.setDamageValue(37);sword.set(DataComponents.CUSTOM_NAME,Component.literal("Inventory QA"));var custom=new CompoundTag();custom.putString("third_party","preserved");sword.set(DataComponents.CUSTOM_DATA,CustomData.of(custom));
            a.getInventory().setItem(0,sword);a.getInventory().setItem(39,new ItemStack(Items.DIAMOND_HELMET));a.getInventory().setItem(40,new ItemStack(Items.SHIELD));a.getInventory().selected=3;
            check(PlayerInventoryBanks.select(a,bank("qa:first"))&&a.getInventory().isEmpty(),"new bank starts empty, no generated clones");
            a.getInventory().setItem(9,new ItemStack(Items.EMERALD,5));a.getInventory().setItem(40,new ItemStack(Items.APPLE,2));
            PlayerInventoryBanks.select(a,CanvasPlayerInventory.Selection.BASE);check(ItemStack.matches(a.getInventory().getItem(0),sword)&&a.getInventory().getItem(39).is(Items.DIAMOND_HELMET)&&a.getInventory().getItem(40).is(Items.SHIELD)&&a.getInventory().selected==3,"native components armor offhand and selected hotbar restore");
            a.inventoryMenu.setCarried(new ItemStack(Items.STONE));check(!PlayerInventoryBanks.select(a,bank("qa:first"))&&PlayerInventoryBanks.active(a).equals(CanvasPlayerInventory.ORIGINAL),"cursor defers switch without dropping or duplication");a.inventoryMenu.setCarried(ItemStack.EMPTY);
            a.inventoryMenu.getSlot(1).set(new ItemStack(Items.STICK));check(!PlayerInventoryBanks.select(a,bank("qa:first")),"craft grid defers switch");a.inventoryMenu.getSlot(1).set(ItemStack.EMPTY);
            PlayerInventoryBanks.select(a,bank("qa:first"));var saved=a.saveWithoutId(new CompoundTag());restored.load(saved);
            check(PlayerInventoryBanks.active(restored).equals("qa:first")&&restored.getInventory().getItem(9).getCount()==5,"active bank survives complete native player NBT roundtrip");
            PlayerInventoryBanks.select(restored,CanvasPlayerInventory.Selection.BASE);check(ItemStack.matches(restored.getInventory().getItem(0),sword),"inactive bank survives native NBT roundtrip");
            check(!PlayerInventoryBanks.managed(b)&&b.getInventory().isEmpty(),"player banks never shared");
            // Unknown/unreadable item keeps the original active inventory and inactive bytes intact.
            var corrupt=restored.getPersistentData().getCompound("reality:inventory_banks").getCompound("banks").getCompound("qa:first");var before=corrupt.copy();corrupt.getList("items",10).getCompound(0).getCompound("item").putString("id","missingmod:missing_item");
            try{PlayerInventoryBanks.select(restored,bank("qa:first"));throw new GameTestAssertException("unknown item was accepted");}catch(IllegalStateException expected){check(ItemStack.matches(restored.getInventory().getItem(0),sword),"decode failure preserves live items");}
            restored.getPersistentData().getCompound("reality:inventory_banks").getCompound("banks").put("qa:first",before);
            // Override keepInventory deliberately, but only one inactive bank's offhand slot.
            var death=new CanvasPlayerInventory.Death("selected","list",Set.of("qa:first"),Set.of(40),false);
            PlayerInventoryBanks.select(restored,new CanvasPlayerInventory.Selection(CanvasPlayerInventory.ORIGINAL,death));level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(true,server);restored.captureDrops(drops);
            var method=Player.class.getDeclaredMethod("dropEquipment");method.setAccessible(true);method.invoke(restored);
            check(drops.size()==1&&drops.getFirst().getItem().is(Items.APPLE)&&drops.getFirst().getItem().getCount()==2,"native death hook drops only selected inactive bank/slot even with keepInventory");
            method.invoke(restored);check(drops.size()==1,"same death does not withdraw twice");
            respawn.restoreFrom(restored,false);check(ItemStack.matches(respawn.getInventory().getItem(0),sword),"retained active items survive native respawn");
            PlayerInventoryBanks.select(respawn,bank("qa:first"));check(respawn.getInventory().getItem(40).isEmpty()&&respawn.getInventory().getItem(9).getCount()==5,"selected drop removed exactly once, other stored slots retained");
            var doc=JsonParser.parseString("""
              {"privateContent":{"studio":{"variables":[{"id":"inventoryqa:mode","name":"模式","domain":"player","initial":0}],"canvas":{"boards":[{"id":"inventoryqa","name":"背包规则","nodes":[
              {"id":"root","type":"object","kind":"player","props":{}},{"id":"gate","type":"check","mode":"all","priority":10,"conditions":[{"source":"actor","ref":"inventoryqa:mode","op":">","right":"number","value":2}]},
              {"id":"out","type":"effect","effect":"inventory","target":"actor","inventoryProfile":"qa:conditional"}],"edges":[{"from":"root","to":"gate","port":"next"},{"from":"gate","to":"out","port":"yes"}]}]}}}}
              """).getAsJsonObject();
            var published=ExternalRuleService.publish(a,doc,"inventoryqa");var id=VariableId.parse("inventoryqa:mode");var def=mod.getPlayerStateManager().getVariableRegistry().find(id).orElseThrow();var own=mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
            own.set(def,3);PlayerInventoryRules.update(a);check(PlayerInventoryBanks.active(a).equals("qa:conditional"),"published current value selects new bank");own.set(def,0);PlayerInventoryRules.update(a);check(ItemStack.matches(a.getInventory().getItem(0),sword),"current value loss restores original without historical qualification");
            own.set(def,3);PlayerInventoryRules.update(a);ExternalRuleService.setEnabled("external:"+published.get("id").getAsString(),false);PlayerInventoryRules.update(a);check(PlayerInventoryBanks.active(a).equals(CanvasPlayerInventory.ORIGINAL),"rule disable returns original without deleting saved bank");
            ExternalRuleService.start(server,isolated);PlayerInventoryRules.update(a);check(PlayerInventoryBanks.active(a).equals(CanvasPlayerInventory.ORIGINAL),"rule off survives store reload");
            level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(false,server);
            PlayerInventoryBanks.select(a,new CanvasPlayerInventory.Selection(CanvasPlayerInventory.ORIGINAL,new CanvasPlayerInventory.Death("selected","active",Set.of(),Set.of(40),true)));
            a.captureDrops(drops);method.invoke(a);check(a.getInventory().getItem(40).isEmpty()&&ItemStack.matches(a.getInventory().getItem(0),sword),"keepInventory=false still retains all unselected slots");
            b.restoreFrom(a,false);check(ItemStack.matches(b.getInventory().getItem(0),sword)&&b.getInventory().getItem(40).isEmpty(),"actual respawn restores retained slots even when vanilla keepInventory is false");a.captureDrops(null);
            // A foreign capture/drop callback may throw after observing an item. Never replay it.
            fault.getInventory().setItem(0,new ItemStack(Items.EMERALD,7));
            PlayerInventoryBanks.select(fault,bank("qa:fault"));PlayerInventoryBanks.select(fault,CanvasPlayerInventory.Selection.BASE);
            fault.captureDrops(new ArrayList<ItemEntity>(){@Override public boolean add(ItemEntity item){throw new IllegalStateException("QA simulated foreign drop hook failure");}});
            method.invoke(fault);check(fault.getPersistentData().getBoolean("reality:inventory_death_hold")&&fault.getInventory().isEmpty(),"uncertain drops do not crash native death or return to live inventory");
            check(fault.getPersistentData().getCompound("reality:inventory_banks").getList("uncertainDrops",10).size()==1,"uncertain native stack saved for manual reconciliation");
            faultRespawn.restoreFrom(fault,false);check(faultRespawn.getPersistentData().getBoolean("reality:inventory_death_hold"),"manual recovery boundary survives respawn");
            try{PlayerInventoryBanks.select(faultRespawn,bank("qa:fault"));throw new GameTestAssertException("uncertain death allowed auto switching");}catch(IllegalStateException expected){}
            RealityMod.LOGGER.info("INVENTORY_BANKS_PASS native 41 slots/components, isolation, cursor/craft deferral, save/reload, unknown-item preservation, exact custom death, keepInventory, respawn, publish/current values/off/reload");h.succeed();
        }finally{fault.captureDrops(null);restored.captureDrops(null);drops.forEach(ItemEntity::discard);offline.run();a.discard();b.discard();restored.discard();respawn.discard();fault.discard();faultRespawn.discard();level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(keep,server);ExternalRuleService.start(server,data);}
    }
    private PlayerInventoryGameTests(){}
}
