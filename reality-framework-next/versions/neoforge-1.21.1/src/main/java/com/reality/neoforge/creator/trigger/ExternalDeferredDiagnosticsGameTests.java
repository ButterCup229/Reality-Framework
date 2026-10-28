package com.reality.neoforge.creator.trigger;

import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.editor.ExternalEditorService;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.*;
import java.util.*;

@GameTestHolder("reality_deferred_diagnostics_qa") @PrefixGameTestTemplate(false)
public final class ExternalDeferredDiagnosticsGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    @GameTest(template="empty",batch="deferred_diagnostics",timeoutTicks=10)
    public static void creator_read_is_private_and_never_advances_or_retries_queue(GameTestHelper h)throws Exception{
        var server=h.getLevel().getServer();var data=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("deferred-diagnostics-"+UUID.randomUUID());var actor=new ExternalEditorGameTests.Actor(h.getLevel());actor.admin=true;
        long now=server.overworld().getGameTime();var tasks=new ArrayList<CanvasDeferredStore.Task>();for(String state:List.of("PENDING","FAILED","EXECUTING"))tasks.add(new CanvasDeferredStore.Task(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),actor.getUUID(),"minecraft:overworld",now,now+100,0,"test",false,null,state,state.equals("FAILED")?"未绑定的测试数值":""));
        var fixture=new CanvasDeferredStore(workspace);fixture.replace(fixture.catalog(),tasks);var bytes=Files.readAllBytes(workspace.resolve("creator-deferred-events.json"));
        try{
            CreatorWorkbenchService.start(server,workspace);ExternalEditorService.start(server,workspace);var before=BlueprintDeferredRuntime.rows();long scans=BlueprintDeferredRuntime.sourceScanCount();
            for(int i=0;i<3;i++){var result=ExternalEditorService.diagnostics(actor);check(result.get("available").getAsBoolean()&&result.get("total").getAsInt()==3,"actual author diagnostic sees loaded queue");check(result.get("uncertain").getAsInt()==1&&result.get("failed").getAsInt()==1,"frozen and failed states remain separate");}
            check(before.equals(BlueprintDeferredRuntime.rows())&&Arrays.equals(bytes,Files.readAllBytes(workspace.resolve("creator-deferred-events.json"))),"reads neither advance nor rewrite queue");check(scans==BlueprintDeferredRuntime.sourceScanCount(),"reads do not locate inventory sources");
            actor.admin=false;try{ExternalEditorService.diagnostics(actor);throw new GameTestAssertException("revoked author saw private queue");}catch(IllegalStateException expected){check(expected.getMessage().contains("权限"),"permission rechecked on every read");}
            check(before.equals(BlueprintDeferredRuntime.rows()),"unauthorized read cannot retry or delete rows");h.succeed();RealityMod.LOGGER.info("DEFERRED_DIAGNOSTICS_NATIVE_PASS loaded private rows, three reads without queue or file mutation, no inventory scans, immediate OP revocation");
        }finally{CreatorWorkbenchService.start(server,data);ExternalEditorService.start(server,data);actor.discard();}
    }
}
