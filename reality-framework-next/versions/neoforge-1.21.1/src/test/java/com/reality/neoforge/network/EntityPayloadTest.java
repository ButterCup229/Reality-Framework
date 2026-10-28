package com.reality.neoforge.network;

import com.reality.common.editor.entity.EntityRuleEditorService.Stage;
import com.reality.core.entity.EntityAttitude;
import com.reality.core.rule.model.*;
import com.reality.neoforge.network.editor.ServerboundConfigureEntityTargetPayload;
import com.reality.neoforge.network.entity.ClientboundEntityProjectionPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EntityPayloadTest {
    @Test void editorRoundTripPreservesTriStateAndScope() {
        var stages = List.of(
                new Stage("target@reality:anger", "GREATER_THAN", 10, "minecraft:cow", "", false, 100.0, 0.0, EntityAttitude.IGNORE, null, 42, false),
                new Stage("reality:san", "LESS_THAN", 50, "", "AB", null, null, null, null, true, 99, true));
        var p = new ServerboundConfigureEntityTargetPayload(UUID.randomUUID(), 9, UUID.randomUUID(),
                TargetKey.parse("minecraft:zombie"), TargetScope.TYPE, false, stages);
        var b = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ServerboundConfigureEntityTargetPayload.write(b, p);
            assertEquals(p, ServerboundConfigureEntityTargetPayload.read(b));
        } finally { b.release(); }
    }
    @Test void rejectsHugeStageCountBeforeAllocation() {
        for (int count : new int[]{-1, 33, Integer.MAX_VALUE}) {
            var b = new FriendlyByteBuf(Unpooled.buffer());
            try {
                b.writeUUID(UUID.randomUUID()); b.writeVarLong(1); b.writeUUID(UUID.randomUUID());
                b.writeUtf("minecraft:cow"); b.writeEnum(TargetScope.TYPE); b.writeBoolean(false); b.writeVarInt(count);
                assertThrows(IllegalArgumentException.class, () -> ServerboundConfigureEntityTargetPayload.read(b));
            } finally { b.release(); }
        }
    }
    @Test void projectionRoundTripAndFiniteGuard() {
        var dimension = ResourceLocation.parse("minecraft:overworld");
        var p = new ClientboundEntityProjectionPayload(dimension, UUID.randomUUID(), false, "minecraft:cow", "Name",
                true, (byte)1, 100, 200, true);
        var b = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ClientboundEntityProjectionPayload.STREAM_CODEC.encode(b, p);
            assertEquals(p, ClientboundEntityProjectionPayload.STREAM_CODEC.decode(b));
        } finally { b.release(); }
        assertThrows(IllegalArgumentException.class, () -> new ClientboundEntityProjectionPayload(
                dimension, UUID.randomUUID(), false, "", "", false, (byte)0, Double.NaN, 100, true));
    }
    @Test void authoredAppearanceRoundTripContainsNoPrivateVariables(){
        var visual=new com.reality.core.creator.content.EntityBlueprint.Visual("baby","minecraft:desert","minecraft:librarian",5,1.5,Map.of("head","minecraft:golden_helmet","offhand","minecraft:shield"));
        var p=new ClientboundEntityProjectionPayload(ResourceLocation.parse("minecraft:overworld"),UUID.randomUUID(),false,"minecraft:villager","画板生物",true,(byte)0,50,100,true,visual,false);
        var b=new FriendlyByteBuf(Unpooled.buffer());try{ClientboundEntityProjectionPayload.STREAM_CODEC.encode(b,p);assertEquals(p,ClientboundEntityProjectionPayload.STREAM_CODEC.decode(b));assertEquals(0,b.readableBytes());}finally{b.release();}
    }
    @Test void sharedCollisionRoundTripIsIndependentOfVisualScale(){
        var visual=new com.reality.core.creator.content.EntityBlueprint.Visual("baby","minecraft:plains","minecraft:none",1,100,Map.of());
        var body=new com.reality.core.creator.content.EntityBlueprint.SharedBody("custom",2,3);
        var p=new ClientboundEntityProjectionPayload(ResourceLocation.parse("minecraft:overworld"),UUID.randomUUID(),false,"minecraft:pig","",false,(byte)0,10,20,true,visual,true,true,body);
        var b=new FriendlyByteBuf(Unpooled.buffer());try{ClientboundEntityProjectionPayload.STREAM_CODEC.encode(b,p);assertEquals(p,ClientboundEntityProjectionPayload.STREAM_CODEC.decode(b));assertEquals(0,b.readableBytes());}finally{b.release();}
    }
}
