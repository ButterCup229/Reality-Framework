package com.reality.neoforge.network;
import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import com.reality.neoforge.network.creator.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BudgetDisplaysCodecTest {
    @Test void boundedSnapshotAndReadOnlyInterestRoundTrip(){
        var row=new CanvasBudgetDisplay(new CanvasBudgetDisplay.Key("item",UUID.randomUUID(),"test:charge"),"主手 · 原物品","储量",false,.25,2,false);
        var p=new BudgetDisplaysPayload("minecraft:overworld",List.of(row),3);var buf=new FriendlyByteBuf(Unpooled.buffer());
        try{BudgetDisplaysPayload.CODEC.encode(buf,p);assertEquals(p,BudgetDisplaysPayload.CODEC.decode(buf));buf.clear();var request=new BudgetDisplaySubscriptionPayload(true);BudgetDisplaySubscriptionPayload.CODEC.encode(buf,request);assertEquals(1,buf.readableBytes());assertEquals(request,BudgetDisplaySubscriptionPayload.CODEC.decode(buf));}finally{buf.release();}
        String json=com.reality.common.creator.schema.CreatorJson.JSON.toJson(p);for(String field:List.of("nextTick","progress","increment","generation","participant"))assertFalse(json.contains(field));
        assertThrows(IllegalArgumentException.class,()->new BudgetDisplaysPayload("minecraft:overworld",List.of(row,row),0));
        assertThrows(IllegalArgumentException.class,()->new BudgetDisplaysPayload("minecraft:overworld",List.of(),-1));
    }
    @Test void oversizeRejectedBeforeAllocation(){var buf=new FriendlyByteBuf(Unpooled.buffer());try{buf.writeVarInt(262_144*3+1);assertThrows(RuntimeException.class,()->BudgetDisplaysPayload.CODEC.decode(buf));}finally{buf.release();}}
}
