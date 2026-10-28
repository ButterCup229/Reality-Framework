package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.content.ExternalContentDelivery;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintEquipmentRuntime;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;

/** The runtime source is a real occupied slot or the exact received stack, never an event copy. */
@GameTestHolder("reality_js_equipment_qa") @PrefixGameTestTemplate(false)
public final class ExternalEquipmentJavaScriptGameTests {
    private static ExternalPhysicalJavaScriptGameTests.Fixture active;private static ItemEntity ground;
    @AfterBatch(batch="js_equipment") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(ground!=null)ground.discard();ground=null;if(active!=null)active.close();active=null;}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject document(String event){
        var d=ExternalPhysicalJavaScriptGameTests.document("actor.add('physical:score', 2); world.add('physical:world', 3); self.add('physical:charge', -1);");
        var b=d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        var t=b.getAsJsonArray("nodes").get(1).getAsJsonObject();t.addProperty("type","trigger");t.addProperty("event",event);t.remove("ability");t.remove("parentId");t.remove("params");b.getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");
        if(event.equals("equipment_tick")){
            b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"equipment\",\"type\":\"function\",\"ability\":\"equipment\",\"parentId\":\"root\",\"enabled\":true,\"params\":{\"slot\":\"chest\",\"armor\":8}}"));
            b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"equipment\",\"port\":\"next\",\"mount\":true}"));
        }return d;
    }
    private static double self(ExternalPhysicalJavaScriptGameTests.Fixture f,ItemStack stack){return f.mod.getHolderBridge().ofItemStack(stack).get(VariableId.parse("physical:charge"));}
    @GameTest(template="empty",batch="js_equipment",timeoutTicks=200000)
    public static void equipped_code_revalidates_slot_and_pickup_writes_the_received_original(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        f.step(()->f.await(ExternalContentDelivery.publishAsync(f.a,document("equipment_tick"),"physical-code",true,()->true),()->{
            f.reset();f.use();var original=f.a.getItemBySlot(EquipmentSlot.CHEST);check(!original.isEmpty()&&f.a.getMainHandItem().isEmpty(),"native use equips the exact source");
            BlueprintEquipmentRuntime.refresh(f.a,true);check(f.pending()>0,"occupied equipment tick starts code");
            f.until(()->f.pending()==0,()->{
                check(f.score(f.a)==13&&f.world()==23&&self(f,original)==4,"equipment actor/world/self outputs settle together");
                f.reset();f.later(1,()->{
                    BlueprintEquipmentRuntime.refresh(f.a,true);check(f.pending()>0,"next actual equipment tick starts code");
                    f.a.setItemSlot(EquipmentSlot.CHEST,ItemStack.EMPTY);f.a.setItemInHand(InteractionHand.MAIN_HAND,original);
                    f.until(()->f.pending()==0,()->{
                        check(f.score(f.a)==10&&f.world()==20&&self(f,original)==4,"moving out of slot while code runs rejects old equipment output");
                        f.await(ExternalContentDelivery.publishAsync(f.a,document("pickup"),"physical-code",false,()->true),()->{
                            f.a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ground=new ItemEntity(h.getLevel(),f.a.getX(),f.a.getY(),f.a.getZ(),original);ground.setNoPickUpDelay();h.getLevel().addFreshEntity(ground);ground.playerTouch(f.a);
                            check(ground.isRemoved()&&f.pending()>0,"native pickup accepts a surviving inventory instance");
                            var received=f.a.getMainHandItem();check(!received.isEmpty(),"received item is available in the inventory");
                            f.until(()->f.pending()==0,()->{
                                check(f.score(f.a)==13&&f.world()==23&&self(f,received)==3,"pickup writes received original, never ground snapshot or replacement");
                                RealityMod.LOGGER.info("JS_EQUIPMENT_PICKUP_PASS native equip, equipment-tick transaction, changed-slot rejection, native pickup and exact self");cleanup(h.getLevel());h.succeed();
                            });
                        });
                    });
                });
            });
        }));
    }
    private ExternalEquipmentJavaScriptGameTests(){}
}
