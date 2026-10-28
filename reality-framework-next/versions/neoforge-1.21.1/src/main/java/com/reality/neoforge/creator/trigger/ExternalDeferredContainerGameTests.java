package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.core.holder.VariableChangeJournal;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.holder.DeferredItemHolder;
import com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime;
import com.reality.neoforge.item.blueprint.DeferredItemSources;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.*;

/** Writable vanilla storage, immutable nested components and bounded identity proof. */
@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ExternalDeferredContainerGameTests {
    private static final VariableId SELF=VariableId.parse("delayidentity:self"),PLAYER=VariableId.parse("delayidentity:player");
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    private static double value(ItemStack stack){return ExternalDeferredIdentityGameTests.value(stack);}
    private static UUID identity(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getUUID("reality:holder_id");}
    private static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    private static ItemStack box(ItemStack... contents){var box=new ItemStack(Items.SHULKER_BOX);box.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(contents)));return box;}
    private static ItemStack child(ItemStack box,int slot){return Objects.requireNonNull(box.get(DataComponents.CONTAINER)).getStackInSlot(slot);}
    private static DeferredItemSources.Scan scan(ExternalDeferredIdentityGameTests.Fixture f){return DeferredItemSources.scan(f.level.getServer(),Set.of(identity(f.source)));}
    private static void expectFailure(Runnable action,String message){boolean failed=false;try{action.run();}catch(IllegalStateException expected){failed=true;}check(failed,message);}

    @GameTest(template="empty",batch="external_deferred_ender",timeoutTicks=80)
    public static void delayed_parallel_effects_follow_ender_item_but_keep_original_actor(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h,doc->{
            doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"delayidentity:player\",\"domain\":\"player\",\"initial\":0}"));
            var board=board(doc);board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"actor-out\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"actor\",\"ref\":\"delayidentity:player\",\"value\":1}"));
            for(String source:List.of("wait","parallel"))board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+source+"\",\"to\":\"actor-out\",\"port\":\"next\"}"));
        });try{
            var bridge=RealityMod.getInstance().getHolderBridge();bridge.ofPlayer(f.actor).set(PLAYER,0);bridge.ofPlayer(f.other).set(PLAYER,0);
            UUID id=identity(f.source);f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);f.other.getEnderChestInventory().setItem(4,f.source);
            check(scan(f).find(id).size()==1&&scan(f).find(id).getFirst().position()==null,"ender contents are unique but have no physical self-position");
            f.later(8,()->{try{
                check(f.world()==1&&value(f.other.getEnderChestInventory().getItem(4))==11,"parallel branches write the actual ender slot and shared effects once");
                check(bridge.ofPlayer(f.actor).get(PLAYER)==1&&bridge.ofPlayer(f.other).get(PLAYER)==0,"original actor retained after item transfer");
                check(id.equals(identity(f.source))&&BlueprintDeferredRuntime.rows().isEmpty(),"staged copy neither remints identity nor leaves completed waits");
                RealityMod.LOGGER.info("EXTERNAL_DEFERRED_ENDER_PASS actual slot, original actor, parallel shared output and stable identity");h.succeed();
            }finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }

    @GameTest(template="empty",batch="external_deferred_open_chest",timeoutTicks=100)
    public static void closed_chest_waits_until_real_menu_reopens(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h);var pos=h.absolutePos(new BlockPos(2,2,1));
        try{
            f.level.setBlockAndUpdate(pos,Blocks.CHEST.defaultBlockState());var chest=(ChestBlockEntity)f.level.getBlockEntity(pos);check(chest!=null,"real chest created");
            f.other.setPos(pos.getCenter());f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);chest.setItem(3,f.source);
            f.other.containerMenu=ChestMenu.threeRows(11,f.other.getInventory(),chest);
            check(scan(f).find(identity(f.source)).size()==1,"opened native chest exposes actual slot");f.other.containerMenu=f.other.inventoryMenu;
            f.later(7,()->{check(f.world()==0&&value(chest.getItem(3))==10&&BlueprintDeferredRuntime.rows().size()==2,"closed container is not scanned or mistaken for destroyed item");f.other.containerMenu=ChestMenu.threeRows(12,f.other.getInventory(),chest);net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.player.PlayerContainerEvent.Open(f.other,f.other.containerMenu));});
            f.later(10,()->check(f.world()==1&&BlueprintDeferredRuntime.rows().isEmpty(),"native menu-open event wakes the missing source before its old retry deadline"));
            f.later(35,()->{try{
                check(f.world()==1&&value(chest.getItem(3))==11&&BlueprintDeferredRuntime.rows().isEmpty(),"reopened actual chest resumes once");
                RealityMod.LOGGER.info("EXTERNAL_DEFERRED_CHEST_PASS closed wait, opened actual-slot write and shared output dedup");h.succeed();
            }finally{f.other.containerMenu=f.other.inventoryMenu;f.level.removeBlock(pos,false);f.close();}});
        }catch(Throwable error){f.other.containerMenu=f.other.inventoryMenu;f.level.removeBlock(pos,false);f.close();throw error;}
    }

    @GameTest(template="empty",batch="external_deferred_open_shulker",timeoutTicks=80)
    public static void placed_shulker_menu_writes_real_container(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h);var pos=h.absolutePos(new BlockPos(2,2,1));
        try{
            f.level.setBlockAndUpdate(pos,Blocks.SHULKER_BOX.defaultBlockState());var shulker=(ShulkerBoxBlockEntity)f.level.getBlockEntity(pos);check(shulker!=null,"real shulker created");
            f.other.setPos(pos.getCenter());f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);shulker.setItem(5,f.source);
            f.other.containerMenu=new ShulkerBoxMenu(13,f.other.getInventory(),shulker);
            f.later(8,()->{try{
                check(f.world()==1&&value(shulker.getItem(5))==11&&BlueprintDeferredRuntime.rows().isEmpty(),"placed shulker is committed to actual inventory");
                RealityMod.LOGGER.info("EXTERNAL_DEFERRED_SHULKER_PASS actual placed shulker native menu writeback");h.succeed();
            }finally{f.other.containerMenu=f.other.inventoryMenu;f.level.removeBlock(pos,false);f.close();}});
        }catch(Throwable error){f.other.containerMenu=f.other.inventoryMenu;f.level.removeBlock(pos,false);f.close();throw error;}
    }

    @GameTest(template="empty",batch="external_deferred_nested",timeoutTicks=80)
    public static void immutable_nested_containers_rebuild_leaf_to_root_without_remint(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h);try{
            UUID id=identity(f.source);f.start();var root=box(new ItemStack(Items.DIAMOND,3),box(new ItemStack(Items.APPLE,2),f.source));
            var before=root.copy();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);f.other.getInventory().setItem(8,root);
            f.later(8,()->{try{
                var actual=f.other.getInventory().getItem(8);var leaf=child(child(actual,1),1);
                check(actual==root&&value(leaf)==11&&id.equals(identity(leaf))&&f.world()==1,"nested leaf committed to original root with exact UUID");
                check(value(child(child(before,1),1))==10,"immutable prior snapshot never changed");
                check(child(actual,0).getCount()==3&&child(child(actual,1),0).getCount()==2,"untouched siblings preserved");
                check(BlueprintDeferredRuntime.rows().isEmpty(),"both shared delayed branches completed together");
                RealityMod.LOGGER.info("EXTERNAL_DEFERRED_NESTED_PASS two-level immutable reconstruction, stable UUID and preserved siblings");h.succeed();
            }finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }

    @GameTest(template="empty",batch="external_deferred_locator",timeoutTicks=40)
    public static void actual_addresses_deduplicate_aliases_but_never_partial_or_duplicate_sources(GameTestHelper h)throws Exception{
        try(var f=new ExternalDeferredIdentityGameTests.Fixture(h)){
            UUID id=identity(f.source);var found=scan(f);check(found.complete()&&found.find(id).size()==1,"inventory and its menu aliases are one source");
            var boundary=DeferredItemSources.scan(f.level.getServer(),Set.of(id),found.visited(),8);check(boundary.complete()&&boundary.find(id).size()==1,"exact full-scan budget succeeds");
            var partial=DeferredItemSources.scan(f.level.getServer(),Set.of(id),1,8);check(!partial.complete()&&partial.find(id).isEmpty(),"found-before-budget-exhaustion is never declared unique");
            f.other.getEnderChestInventory().setItem(0,f.source.copy());check(scan(f).find(id).size()==2,"inventory and ender same-UUID copies are ambiguous");f.other.getEnderChestInventory().setItem(0,ItemStack.EMPTY);
            f.actor.setItemInHand(InteractionHand.MAIN_HAND,box(f.source.copy(),f.source.copy()));check(scan(f).find(id).size()==2,"distinct nested slots retain distinct physical identity");
            var depth=DeferredItemSources.scan(f.level.getServer(),Set.of(id),32768,0);check(!depth.complete()&&depth.find(id).isEmpty(),"incomplete nesting cannot prove uniqueness");
            f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);var left=new SimpleContainer(27);var right=new SimpleContainer(27);left.setItem(0,f.source);
            f.actor.containerMenu=ChestMenu.sixRows(20,f.actor.getInventory(),new CompoundContainer(left,right));
            f.other.containerMenu=ChestMenu.sixRows(21,f.other.getInventory(),new CompoundContainer(left,right));
            check(scan(f).find(id).size()==1,"two double-chest wrapper menus identify one physical slot");right.setItem(0,f.source);
            check(scan(f).find(id).size()==2,"the exact same Java stack in two physical slots is still ambiguous");
            f.actor.containerMenu=f.actor.inventoryMenu;f.other.containerMenu=f.other.inventoryMenu;
            var privateContents=new UnsupportedContents();privateContents.setItem(0,f.source);f.other.containerMenu=ChestMenu.threeRows(22,f.other.getInventory(),privateContents);
            var unsupported=scan(f);check(unsupported.find(id).isEmpty()&&unsupported.diagnostic().contains("私有库存"),"private inventory is diagnosed and never snapshot-adopted");f.other.containerMenu=f.other.inventoryMenu;
            RealityMod.LOGGER.info("EXTERNAL_DEFERRED_LOCATOR_PASS bounded scan, exact budget, nesting cutoff, aliases, duplicate physical slots and private-inventory refusal");h.succeed();
        }
    }
    private static final class UnsupportedContents extends SimpleContainer {UnsupportedContents(){super(27);}}

    @GameTest(template="empty",batch="external_deferred_container_cas",timeoutTicks=40)
    public static void nested_writeback_checks_snapshot_and_discards_rollback_notifications(GameTestHelper h)throws Exception{
        try(var f=new ExternalDeferredIdentityGameTests.Fixture(h)){
            UUID id=identity(f.source);var root=box(f.source,new ItemStack(Items.DIAMOND,3));f.actor.setItemInHand(InteractionHand.MAIN_HAND,root);
            var lease=scan(f).find(id).getFirst();var changes=new ArrayList<VariableChangeJournal.Change>();VariableChangeJournal.listen(changes::addAll);
            try{
                try(var transaction=VariableChangeJournal.batch()){
                    DeferredItemHolder.staged(lease.working(),id).set(SELF,12);check(changes.isEmpty()&&value(child(root,0))==10,"staged changes are not yet physical or published");
                    lease.commit();check(changes.isEmpty()&&value(child(root,0))==12,"physical commit precedes journal publication");lease.rollback();
                }
                check(changes.isEmpty()&&value(child(root,0))==10,"rollback restores nested tree and discards notifications");
                var changed=scan(f).find(id).getFirst();
                try(var ignored=VariableChangeJournal.batch()){
                    DeferredItemHolder.staged(changed.working(),id).set(SELF,99);root.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(f.source,new ItemStack(Items.DIAMOND,7))));
                    expectFailure(changed::commit,"changed sibling snapshot refuses stale writeback");
                }
                check(changes.isEmpty()&&value(child(root,0))==10&&child(root,1).getCount()==7,"CAS failure preserves concurrent data and emits nothing");
                var replaced=scan(f).find(id).getFirst();f.actor.setItemInHand(InteractionHand.MAIN_HAND,root.copy());expectFailure(replaced::commit,"equal-looking replacement reference is not original source");
                var fresh=scan(f);var committed=fresh.find(id).getFirst();
                try(var transaction=VariableChangeJournal.batch()){
                    DeferredItemHolder.staged(committed.working(),id).set(SELF,13);committed.commit();fresh.committed(committed);check(changes.isEmpty(),"success still buffered until transaction closes");transaction.commit();
                }
                check(changes.size()==1&&value(child(f.actor.getMainHandItem(),0))==13,"successful physical write publishes one committed change");
                check(fresh.current()&&id.equals(identity(child(f.actor.getMainHandItem(),0))),"committed baseline refreshed and leaf identity unchanged");
                RealityMod.LOGGER.info("EXTERNAL_DEFERRED_CONTAINER_CAS_PASS immutable rollback, stale/ref-replaced root refusal and commit-only notifications");h.succeed();
            }finally{VariableChangeJournal.listen(null);ExternalRuleService.refreshChangeListener();}
        }
    }

    @GameTest(template="empty",batch="external_deferred_ender_range",timeoutTicks=100)
    public static void ender_self_range_waits_instead_of_borrowing_actor_position(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h,doc->{for(var entry:board(doc).getAsJsonArray("nodes")){
            var node=entry.getAsJsonObject();if(!node.get("type").getAsString().equals("trigger"))continue;
            node.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("exit","cancel");
            node.getAsJsonObject("mounts").add("range",JsonParser.parseString("{\"enabled\":true,\"mode\":\"inside\",\"region\":{\"subject\":\"self\",\"shape\":\"sphere\",\"origin\":\"actor\",\"dimension\":\"*\",\"radius\":20}}"));
        }});try{
            f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);f.other.getEnderChestInventory().setItem(0,f.source);
            f.later(7,()->{check(f.world()==0&&value(f.source)==10&&BlueprintDeferredRuntime.rows().size()==2,"ender self-position is unavailable, neither inside nor outside");f.other.getEnderChestInventory().setItem(0,ItemStack.EMPTY);f.other.setItemInHand(InteractionHand.MAIN_HAND,f.source);});
            f.later(35,()->{try{
                check(f.world()==1&&value(f.source)==11&&BlueprintDeferredRuntime.rows().isEmpty(),"return to physical carried location resumes self-range wait");
                RealityMod.LOGGER.info("EXTERNAL_DEFERRED_ENDER_RANGE_PASS unknown self position waits without borrowing actor and recovers on real location");h.succeed();
            }finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }

    @GameTest(template="empty",batch="external_deferred_sleep_cost",timeoutTicks=100)
    public static void predue_actor_range_watches_do_not_scan_any_inventory(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h,doc->{for(var entry:board(doc).getAsJsonArray("nodes")){
            var node=entry.getAsJsonObject();if(!node.get("type").getAsString().equals("trigger"))continue;
            node.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("ticks",60);
            node.getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("exit","cancel");
            node.getAsJsonObject("mounts").add("range",JsonParser.parseString("{\"enabled\":true,\"mode\":\"inside\",\"region\":{\"subject\":\"actor\",\"shape\":\"sphere\",\"origin\":\"actor\",\"dimension\":\"*\",\"radius\":20}}"));
        }});try{
            f.start();f.later(30,()->check(BlueprintDeferredRuntime.sourceScanCount()==0&&f.world()==0,"actor-only cancellation checks need no pre-due inventory queries"));
            f.later(70,()->{try{
                check(BlueprintDeferredRuntime.sourceScanCount()==1&&f.world()==1&&value(f.source)==11,"one complete inventory snapshot is built only when the effects become due");
                RealityMod.LOGGER.info("EXTERNAL_DEFERRED_SLEEP_COST_PASS 60-tick actor-range wait performs zero predue source scans and one due scan");h.succeed();
            }finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }

    @GameTest(template="empty",batch="external_deferred_batch_cost",timeoutTicks=80)
    public static void six_due_groups_share_one_source_scan_and_rebuild_the_same_nested_root_safely(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h);try{
            var items=new ArrayList<ItemStack>();items.add(f.source);f.start();
            for(int i=1;i<6;i++){
                var copy=f.source.copy();CustomData.update(DataComponents.CUSTOM_DATA,copy,data->data.putUUID("reality:holder_id",UUID.randomUUID()));items.add(copy);f.actor.getInventory().setItem(i,copy);
                com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime.event(f.level,f.actor,copy,com.reality.core.event.EventType.ON_USE_AIR,"batch-source:"+i+":"+UUID.randomUUID());
            }
            check(BlueprintDeferredRuntime.rows().size()==12,"six independent causal groups each have two shared-output branches");
            for(int i=0;i<6;i++)f.actor.getInventory().setItem(i,ItemStack.EMPTY);var root=box(items.toArray(ItemStack[]::new));f.actor.setItemInHand(InteractionHand.MAIN_HAND,root);
            f.later(8,()->{try{
                check(f.world()==6&&BlueprintDeferredRuntime.rows().isEmpty(),"all six due groups completed without the old four-rescan cutoff");
                check(BlueprintDeferredRuntime.sourceScanCount()==1,"shrinking pending IDs does not invalidate the shared same-tick source index");
                for(int i=0;i<6;i++)check(value(child(root,i))==11&&identity(child(root,i)).equals(identity(items.get(i))),"each nested physical leaf retains its identity and receives exactly its own write");
                RealityMod.LOGGER.info("EXTERNAL_DEFERRED_BATCH_COST_PASS six groups share one complete source scan and preserve sequential nested sibling commits");h.succeed();
            }finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }

    @GameTest(template="empty",batch="external_deferred_missing_backoff",timeoutTicks=220)
    public static void long_missing_source_backs_off_and_native_inventory_observation_wakes_it_promptly(GameTestHelper h)throws Exception{
        var f=new ExternalDeferredIdentityGameTests.Fixture(h);try{
            f.start();f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            f.later(165,()->check(BlueprintDeferredRuntime.sourceScanCount()==4&&f.world()==0&&BlueprintDeferredRuntime.rows().size()==2,"165 ticks of unavailable storage use only 20/40/80/160-tick backed-off scans, not per-tick or per-branch scans"));
            f.later(170,()->{f.other.setItemInHand(InteractionHand.MAIN_HAND,f.source);BlueprintDeferredRuntime.observe(f.source,f.other);});
            f.later(175,()->{try{
                check(f.world()==1&&value(f.source)==11&&BlueprintDeferredRuntime.rows().isEmpty(),"existing inventory observation wakes the original item without waiting until the backed-off deadline");
                check(BlueprintDeferredRuntime.sourceScanCount()==5,"prompt wake performs exactly one additional shared scan");
                RealityMod.LOGGER.info("EXTERNAL_DEFERRED_BACKOFF_PASS bounded missing-source retries, no sleeping full-inventory polling and prompt native carried-item wake");h.succeed();
            }finally{f.close();}});
        }catch(Throwable error){f.close();throw error;}
    }
    private ExternalDeferredContainerGameTests(){}
}
