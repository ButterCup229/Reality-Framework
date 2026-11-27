package com.reality.neoforge.network;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.ItemBudgetView;
import com.reality.core.creator.script.CanvasJavaScript;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.neoforge.client.state.ClientItemBlueprintCache;
import com.reality.neoforge.network.creator.ItemBlueprintsPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class ItemBlueprintCodecTest {
    @Test void stoppedContentKeepsIntrinsicTextWithoutReactivatingCapabilities(){
        var id=java.util.UUID.randomUUID();var owner=java.util.UUID.randomUUID();
        var text=new com.reality.core.creator.content.ObjectText("§e太空餐","说明");
        var caps=new ItemBlueprint.Capabilities(null,null,null,java.util.Set.of(),null,null,null,null,null,16);
        var node=new CanvasItemProgram.Node(owner,"编辑卡片名","minecraft:apple",null,true,List.of(),0,List.of(),caps,null,"minecraft:apple",null,text);
        var item=new ItemBlueprint(id,"画板名","minecraft:apple","",caps,List.of(),java.util.Map.of(),java.util.Map.of(),new CanvasItemProgram(List.of(node)));
        var p=new ItemBlueprintsPayload(new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)),java.util.Set.of(id));
        var b=new FriendlyByteBuf(Unpooled.buffer());
        try{
            ItemBlueprintsPayload.STREAM_CODEC.encode(b,p);var decoded=ItemBlueprintsPayload.STREAM_CODEC.decode(b);
            ClientItemBlueprintCache.replace(decoded.catalog().items());ClientItemBlueprintCache.setInactive(java.util.Set.of(id));
            assertTrue(ClientItemBlueprintCache.find(id).isEmpty());assertEquals(text,ClientItemBlueprintCache.baseText(id,"").orElseThrow());
            assertEquals(16,decoded.catalog().items().getFirst().capabilities().stackLimit());
            assertTrue(ClientItemBlueprintCache.baseText(id,"unknown-instance").isEmpty());
        }finally{b.release();ClientItemBlueprintCache.clear();}
    }
    @Test void physicalCodeNeverAppearsInTemplateOrInstanceWire(){
        var owner=java.util.UUID.randomUUID();var script=new CanvasJavaScript(java.util.UUID.randomUUID(),"// private-wire-marker\nself.add('secret:charge', -1);",java.util.Map.of("self",new CanvasJavaScript.Access(java.util.Map.of("secret:charge",new CanvasJavaScript.Binding("secret:charge",com.reality.core.variable.VariableDomain.ITEM)),java.util.Set.of("secret:charge"),java.util.Set.of("secret:charge"),java.util.Set.of(),java.util.Set.of())));
        var program=new CanvasEventProgram(owner,com.reality.core.event.EventType.ON_USE_AIR,List.of(new CanvasEventProgram.Node(List.of(),true,0,null,List.of(new CanvasItemProgram.Edge(1,true)),null,true,null),new CanvasEventProgram.Node(List.of(),true,0,null,List.of(),null,false,script)),java.util.UUID.randomUUID(),null);
        var canvas=new CanvasItemProgram(List.of(new CanvasItemProgram.Node(owner,"外观","minecraft:apple",null,true,List.of(),0,List.of())));
        var raw=new ItemBlueprint(java.util.UUID.randomUUID(),"私有代码","minecraft:apple","",ItemBlueprint.Capabilities.empty(),List.of(),java.util.Map.of(),java.util.Map.of(),canvas,List.of(program));
        assertTrue(raw.requiresIndividual(),"self permission needs original instance even without static self outputs");
        var payload=new ItemBlueprintsPayload(new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(raw)));assertEquals(java.util.Set.of(raw.id()),payload.individual());
        var buf=new FriendlyByteBuf(Unpooled.buffer());try{
            ItemBlueprintsPayload.STREAM_CODEC.encode(buf,payload);assertFalse(buf.toString(0,buf.readableBytes(),java.nio.charset.StandardCharsets.UTF_8).contains("private-wire-marker"));
            var decoded=ItemBlueprintsPayload.STREAM_CODEC.decode(buf);assertTrue(decoded.catalog().items().getFirst().events().isEmpty());assertEquals(payload,decoded);
        }finally{buf.release();}
        var snapshot=new com.reality.neoforge.network.creator.ItemDefinitionSnapshotPayload(com.reality.common.creator.content.ItemDefinitionSnapshotStore.fingerprint(raw),raw,true);
        buf=new FriendlyByteBuf(Unpooled.buffer());try{
            com.reality.neoforge.network.creator.ItemDefinitionSnapshotPayload.STREAM_CODEC.encode(buf,snapshot);assertFalse(buf.toString(0,buf.readableBytes(),java.nio.charset.StandardCharsets.UTF_8).contains("secret:charge"));
            var decoded=com.reality.neoforge.network.creator.ItemDefinitionSnapshotPayload.STREAM_CODEC.decode(buf);assertEquals(snapshot,decoded);assertTrue(decoded.definition().events().isEmpty());
        }finally{buf.release();}
    }
    @Test void budgetViewDeltaCarriesOnlyOpaqueIdentityAndNodeAndStrictlyBoundedCodec(){
        var physical=java.util.UUID.randomUUID();var template=java.util.UUID.randomUUID();String revision="a".repeat(64);
        var key=new ItemBudgetView.Key(physical,template,"",revision,ItemBlueprint.Form.HELD);
        var rows=List.of(new ItemBudgetView(key,false,true,java.util.UUID.randomUUID()),new ItemBudgetView(new ItemBudgetView.Key(physical,template,"",revision,ItemBlueprint.Form.GROUND),true,false,null));
        var payload=new com.reality.neoforge.network.creator.ItemBudgetViewsPayload("minecraft:overworld",rows);
        var buf=new FriendlyByteBuf(Unpooled.buffer());try{com.reality.neoforge.network.creator.ItemBudgetViewsPayload.CODEC.encode(buf,payload);assertEquals(payload,com.reality.neoforge.network.creator.ItemBudgetViewsPayload.CODEC.decode(buf));}finally{buf.release();}
        assertThrows(IllegalArgumentException.class,()->new com.reality.neoforge.network.creator.ItemBudgetViewsPayload("minecraft:overworld",java.util.Collections.nCopies(129,rows.getFirst())));
        assertThrows(IllegalArgumentException.class,()->new ItemBudgetView(key,true,true,null));
    }
    @Test void projectedPlacementKeepsInteractionPredictionWithoutSendingChestOrEffects(){
        var owner=java.util.UUID.randomUUID();var flowId=java.util.UUID.randomUUID();
        var canvas=new CanvasItemProgram(List.of(new CanvasItemProgram.Node(owner,"方块","minecraft:stone",null,true,List.of(),0,List.of())));
        var chest=new BlockBlueprint.Container(java.util.UUID.randomUUID(),List.of(com.reality.core.container.ContainerItem.of(0,"minecraft:diamond",12)));
        var flow=new BlockBlueprint(flowId,canvas,java.util.Map.of(owner,new BlockBlueprint.Properties(true,true,false,false,1d,"minecraft:diamond",chest)),java.util.Map.of());
        var item=new ItemBlueprint(java.util.UUID.randomUUID(),"container","minecraft:stone","",ItemBlueprint.Capabilities.empty(),List.of(),java.util.Map.of(),java.util.Map.of(),null,List.of(),java.util.Map.of(owner,flow));
        var payload=new ItemBlueprintsPayload(new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)));var buf=new FriendlyByteBuf(Unpooled.buffer());
        try{ItemBlueprintsPayload.STREAM_CODEC.encode(buf,payload);var decoded=ItemBlueprintsPayload.STREAM_CODEC.decode(buf);assertEquals(payload,decoded);
            assertNull(decoded.catalog().items().getFirst().placements().get(owner).properties().get(owner).container());
            ClientItemBlueprintCache.replace(decoded.catalog().items(),decoded.individual(),decoded.hints().interactions());
            assertTrue(ClientItemBlueprintCache.predictsInteraction(item.id(),flowId,owner));assertFalse(ClientItemBlueprintCache.predictsInteraction(item.id(),flowId,java.util.UUID.randomUUID()));
            ClientItemBlueprintCache.replace(List.of());assertFalse(ClientItemBlueprintCache.predictsInteraction(item.id(),flowId,owner));
        }finally{buf.release();ClientItemBlueprintCache.clear();}
    }
    @Test void ordinaryTemplateWireStripsPrivateDataButRetainsSinglePieceHint(){
        var raw=new ItemBlueprint(java.util.UUID.randomUUID(),"私有初始值","minecraft:apple","",ItemBlueprint.Capabilities.empty(),List.of(),java.util.Map.of("secret:energy",17d));
        var p=new ItemBlueprintsPayload(new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(raw)));
        assertTrue(p.catalog().items().getFirst().initialValues().isEmpty());assertEquals(java.util.Set.of(raw.id()),p.individual());
        var buf=new FriendlyByteBuf(Unpooled.buffer());try{ItemBlueprintsPayload.STREAM_CODEC.encode(buf,p);var result=ItemBlueprintsPayload.STREAM_CODEC.decode(buf);assertEquals(p,result);
            ClientItemBlueprintCache.replace(result.catalog().items(),result.individual());assertTrue(ClientItemBlueprintCache.requiresIndividual(raw.id()));assertFalse(ClientItemBlueprintCache.find(raw.id()).orElseThrow().requiresIndividual());
        }finally{buf.release();ClientItemBlueprintCache.clear();}
        assertFalse(ClientItemBlueprintCache.requiresIndividual(raw.id()));
    }
    @Test void configurationWireSeparatesPrivateReferenceFromPublicContent(){
        var raw=new ItemBlueprint(java.util.UUID.randomUUID(),"单件","minecraft:apple","",ItemBlueprint.Capabilities.empty(),List.of(),java.util.Map.of("secret:energy",17d));
        String reference=com.reality.common.creator.content.ItemDefinitionSnapshotStore.fingerprint(raw);var payload=new com.reality.neoforge.network.creator.ItemDefinitionSnapshotPayload(reference,raw,true);
        assertTrue(payload.definition().initialValues().isEmpty());assertNotEquals(reference,com.reality.common.creator.content.ItemDefinitionSnapshotStore.fingerprint(payload.definition()));
        var buf=new FriendlyByteBuf(Unpooled.buffer());try{com.reality.neoforge.network.creator.ItemDefinitionSnapshotPayload.STREAM_CODEC.encode(buf,payload);var decoded=com.reality.neoforge.network.creator.ItemDefinitionSnapshotPayload.STREAM_CODEC.decode(buf);assertEquals(payload,decoded);
            ClientItemBlueprintCache.acceptSnapshot(reference,decoded.definition(),true);assertEquals(decoded.definition(),ClientItemBlueprintCache.snapshot(reference).orElseThrow());
            assertThrows(IllegalArgumentException.class,()->ClientItemBlueprintCache.acceptSnapshot(reference,raw,true));
        }finally{buf.release();ClientItemBlueprintCache.clear();}
        assertTrue(ClientItemBlueprintCache.snapshot(reference).isEmpty());
    }
    @Test void publicCatalogWireRoundTrip(){var p=new ItemBlueprintsPayload(new ItemBlueprintStore.Catalog(1,List.of(ItemBlueprint.create())));var b=new FriendlyByteBuf(Unpooled.buffer());try{ItemBlueprintsPayload.STREAM_CODEC.encode(b,p);assertEquals(p,ItemBlueprintsPayload.STREAM_CODEC.decode(b));}finally{b.release();}}
    @Test void oversizedPayloadRejectedBeforeRead(){var b=new FriendlyByteBuf(Unpooled.buffer());try{b.writeVarInt(256001);assertThrows(RuntimeException.class,()->ItemBlueprintsPayload.STREAM_CODEC.decode(b));}finally{b.release();}}
    @Test void cacheReplacesWithoutMixingServersAndRejectsDuplicates(){var a=ItemBlueprint.create();var b=ItemBlueprint.create();try{ClientItemBlueprintCache.replace(List.of(a));assertTrue(ClientItemBlueprintCache.find(a.id()).isPresent());ClientItemBlueprintCache.replace(List.of(b));assertTrue(ClientItemBlueprintCache.find(a.id()).isEmpty());assertThrows(IllegalArgumentException.class,()->ClientItemBlueprintCache.replace(List.of(a,a)));assertTrue(ClientItemBlueprintCache.find(b.id()).isPresent());}finally{ClientItemBlueprintCache.clear();}assertTrue(ClientItemBlueprintCache.find(b.id()).isEmpty());}
}
