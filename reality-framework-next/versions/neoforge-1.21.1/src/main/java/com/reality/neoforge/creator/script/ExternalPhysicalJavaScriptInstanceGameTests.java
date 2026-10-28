package com.reality.neoforge.creator.script;

import com.reality.neoforge.creator.content.ExternalItemInstanceEditor;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.gametest.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Independent code editing must never retarget the original while awaiting parse. */
@GameTestHolder("reality_js_instance_qa") @PrefixGameTestTemplate(false)
public final class ExternalPhysicalJavaScriptInstanceGameTests {
    private static ExternalPhysicalJavaScriptGameTests.Fixture active;
    @AfterBatch(batch="js_instance") public static void cleanup(net.minecraft.server.level.ServerLevel level){if(active!=null)active.close();active=null;}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    private static JsonObject read(ExternalPhysicalJavaScriptGameTests.Fixture f)throws Exception{
        var body=new JsonObject();body.addProperty("operation","read");return ExternalItemInstanceEditor.execute(f.a,body,null);
    }
    private static JsonObject request(ExternalPhysicalJavaScriptGameTests.Fixture f,String source)throws Exception{
        var selection=read(f);var body=new JsonObject();body.addProperty("operation","apply");body.add("locator",selection.get("locator"));body.add("expectedRevision",selection.get("revision"));body.add("expectedHash",selection.get("effectiveHash"));
        body.addProperty("boardId","physical-code");body.add("document",ExternalPhysicalJavaScriptGameTests.document(source));return body;
    }
    @GameTest(template="empty",batch="js_instance",timeoutTicks=200000)
    public static void independent_code_uses_lease_and_preserves_other_copies(GameTestHelper h)throws Exception{
        var f=new ExternalPhysicalJavaScriptGameTests.Fixture(h);active=f;
        f.step(()->f.await(f.publish("actor.add('physical:score', 2);",true,()->true),()->{
            f.reset();var original=f.a.getMainHandItem();var other=original.copy();
            var bad=request(f,"actor.add(");
            f.rejection(ExternalItemInstanceEditor.executeAsync(f.a,bad,null,()->true),()->{
                check(BlueprintItemOverrides.reference(original).isEmpty(),"invalid syntax does not write an override");
                var drift=request(f,"actor.add('physical:score', 9);");var waiting=ExternalItemInstanceEditor.executeAsync(f.a,drift,null,()->true);
                f.mod.getHolderBridge().ofItemStack(original).set(VariableId.parse("physical:charge"),7);
                f.rejection(waiting,()->{
                    check(BlueprintItemOverrides.reference(original).isEmpty()&&f.self()==7,"actual self change invalidates instance snapshot without overwriting it");
                    var permission=request(f,"actor.add('physical:score', 9);");var revoked=ExternalItemInstanceEditor.executeAsync(f.a,permission,null,()->true);f.a.admin=false;
                    f.rejection(revoked,()->{
                        f.a.admin=true;check(BlueprintItemOverrides.reference(original).isEmpty(),"revoked creator cannot commit after parse");
                        var request=request(f,"actor.add('physical:score', 9);");var current=new AtomicBoolean(true);var stale=ExternalItemInstanceEditor.executeAsync(f.a,request,null,current::get);current.set(false);
                        f.rejection(stale,()->{
                            var selected=request(f,"actor.add('physical:score', 9);");var replaced=ExternalItemInstanceEditor.executeAsync(f.a,selected,null,()->true);read(f);
                            f.rejection(replaced,()->{
                                var transfer=request(f,"actor.add('physical:score', 9);");var moved=ExternalItemInstanceEditor.executeAsync(f.a,transfer,null,()->true);
                                f.a.setItemInHand(InteractionHand.MAIN_HAND,other);
                                f.rejection(moved,()->{
                                    check(BlueprintItemOverrides.reference(original).isEmpty()&&BlueprintItemOverrides.reference(other).isEmpty(),"different held copy cannot receive original's edit");
                                    f.a.setItemInHand(InteractionHand.MAIN_HAND,original);
                                    var accepted=request(f,"actor.add('physical:score', 9);");
                                    f.await(ExternalItemInstanceEditor.executeAsync(f.a,accepted,null,()->true),()->{
                                        check(!BlueprintItemOverrides.reference(original).isEmpty()&&BlueprintItemOverrides.reference(other).isEmpty()&&f.self()==7,"override only original, preserve its current self value");
                                        f.later(1,()->{f.use();f.until(()->f.pending()==0,()->{
                                            check(f.score(f.a)==20,"edited original commits static+9 instead of template+2");
                                            f.a.setItemInHand(InteractionHand.MAIN_HAND,other);
                                            f.later(1,()->{f.use();f.until(()->f.pending()==0,()->{
                                                check(f.score(f.a)==23,"other physical copy still inherits template code");
                                                f.a.setItemInHand(InteractionHand.MAIN_HAND,original);var restore=request(f,"actor.add('physical:score', 9);");restore.addProperty("operation","restore");
                                                f.await(ExternalItemInstanceEditor.executeAsync(f.a,restore,null,()->true),()->{
                                                    check(BlueprintItemOverrides.reference(original).isEmpty()&&f.self()==7,"restore exact original without resetting self");
                                                    RealityMod.LOGGER.info("JS_PHYSICAL_INSTANCE_PASS syntax, NBT drift, authority, draft, reselect, hand copy guards; exact override and inheritance restore");f.close();active=null;h.succeed();
                                                });
                                            });});
                                        });});
                                    });
                                });
                            });
                        });
                    });
                });
            });
        }));
    }
    private ExternalPhysicalJavaScriptInstanceGameTests(){}
}
