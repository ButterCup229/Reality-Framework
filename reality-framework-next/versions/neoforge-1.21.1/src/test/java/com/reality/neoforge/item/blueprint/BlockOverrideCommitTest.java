package com.reality.neoforge.item.blueprint;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.content.BlockInstanceOverrideStore;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class BlockOverrideCommitTest {
    @TempDir Path data;
    private com.reality.core.creator.content.BlockBlueprint definition(){
        var document=JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"private-block","name":"箱子","nodes":[
              {"id":"root","type":"object","kind":"block","props":{"appearance":"minecraft:chest"}},
              {"id":"box","type":"function","ability":"container","parentId":"root","enabled":true,"params":{"container":true},"slots":[{"slot":0,"item":"minecraft:diamond","count":7}]}],
              "edges":[{"from":"root","to":"box","port":"next","mount":true}]}]}}}}
            """).getAsJsonObject();
        return ExternalContentCompiler.compile(document,"private-block").item().placements().values().iterator().next();
    }
    @Test void committedConfigurationRemainsSuccessfulWhenNotificationThrows()throws Exception{
        var flow=definition();var target=new BlockInstanceOverrideStore.Locator(UUID.randomUUID(),"minecraft:overworld",0,UUID.randomUUID(),flow.id());
        var store=new BlockInstanceOverrideStore(data);var persisted=store.replace(target,0,flow);
        var receipt=new BlueprintBlockOverrides.Snapshot(target,persisted.revision(),BlueprintBlockOverrides.fingerprint(flow),"override",flow,flow);
        var diagnostic=new AtomicInteger();var refreshed=BlueprintBlockOverrides.refreshCommitted(receipt,()->{throw new IllegalStateException("simulated packet error");},error->diagnostic.incrementAndGet());
        assertEquals(1,diagnostic.get());assertFalse(refreshed.warning().isBlank());assertEquals(receipt.revision(),refreshed.revision());assertEquals(receipt.effectiveHash(),refreshed.effectiveHash());
        assertEquals(flow,new BlockInstanceOverrideStore(data).find(target).orElseThrow().definition());assertEquals(1,store.writes());
        assertSame(receipt,BlueprintBlockOverrides.refreshCommitted(receipt,()->{},error->fail("unexpected diagnostic")));
    }
    @Test void publicProjectionKeepsOnlyConsumptionHintInsteadOfChestSeeds(){
        var flow=definition();var hints=BlueprintBlockOverrides.interactionOwners(flow);assertEquals(1,hints.size());
        var projection=BlueprintBlockOverrides.clientProjection(flow);assertTrue(projection.events().isEmpty());assertTrue(projection.initialValues().isEmpty());
        assertTrue(projection.properties().values().stream().allMatch(p->p.container()==null));assertTrue(projection.canvas().nodes().stream().anyMatch(n->hints.contains(n.id())));
        assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJson(projection).contains("minecraft:diamond"));
    }
}
