package com.reality.neoforge.network;

import com.reality.neoforge.client.state.PlayerViewSelection;
import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload;
import com.reality.neoforge.network.entity.ClientboundPlayerViewPayload.Entry;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class PlayerViewPayloadTest {
    private static final ResourceLocation DIMENSION = ResourceLocation.parse("minecraft:overworld");
    private static Entry glow(int color, int priority) {
        return new Entry("glow", "glow", "", 0, true, color, priority, "loaded", 32, false);
    }
    @Test void fixedPlayerUsesItsOwnSourceAndRejectsConflicts(){
        var x=new Entry("skin","skin","",0,true,0xffffff,2,"loaded",0,false,null,null,null,null,"PlayerY");
        var y=new Entry("skin","skin","",0,true,0xffffff,2,"loaded",0,false,null,null,null,null,"PlayerZ");
        assertTrue(PlayerViewSelection.select(List.of(x,y),e->true).isEmpty());
        assertEquals(x,PlayerViewSelection.select(List.of(x,x),e->true).get("skin"));
        var payload=new ClientboundPlayerViewPayload(DIMENSION,UUID.randomUUID(),false,List.of(x));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());try{ClientboundPlayerViewPayload.STREAM_CODEC.encode(buffer,payload);assertEquals(payload,ClientboundPlayerViewPayload.STREAM_CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());}finally{buffer.release();}
        assertThrows(IllegalArgumentException.class,()->new Entry("skin","skin","",0,true,0,2,"loaded",0,false,UUID.randomUUID(),null,null,null,"PlayerY"));
        assertThrows(IllegalArgumentException.class,()->new Entry("skin","skin","",0,true,0,2,"loaded",0,false,null,null,null,null,"@a"));
    }
    @Test void ysmIsExclusiveBoundedAndPartOfConflictIdentity() {
        var skin=new com.reality.core.creator.appearance.YsmSkin("fox","default");
        var entry=new Entry("skin","skin","",0,true,0xffffff,2,"loaded",0,false,null,null,null,skin);
        var payload=new ClientboundPlayerViewPayload(DIMENSION,UUID.randomUUID(),false,List.of(entry));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{ClientboundPlayerViewPayload.STREAM_CODEC.encode(buffer,payload);assertEquals(payload,ClientboundPlayerViewPayload.STREAM_CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());}finally{buffer.release();}
        var other=new Entry("skin","skin","",0,true,0xffffff,2,"loaded",0,false,null,null,null,new com.reality.core.creator.appearance.YsmSkin("fox","red"));
        assertTrue(PlayerViewSelection.select(List.of(entry,other),e->true).isEmpty());
        assertEquals(entry,PlayerViewSelection.select(List.of(entry,entry),e->true).get("skin"));
        assertThrows(IllegalArgumentException.class,()->new Entry("skin","skin","",0,true,0,2,"loaded",0,false,UUID.randomUUID(),null,null,skin));
        assertThrows(IllegalArgumentException.class,()->new Entry("skin","skin","",0,false,0,2,"loaded",0,false,null,null,null,skin));
        assertThrows(IllegalArgumentException.class,()->new Entry("glow","glow","",0,true,0,2,"loaded",0,false,null,null,null,skin));
    }
    @Test void boundedResolvedResultsRoundTripWithoutAnyRuleInputs() {
        var payload = new ClientboundPlayerViewPayload(DIMENSION, UUID.randomUUID(), false, List.of(
                glow(0xaa5522, 9), new Entry("value:reality:san", "value", "理智", 19.5, true,
                0x123456, 11, "view", 32, true)));
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ClientboundPlayerViewPayload.STREAM_CODEC.encode(buffer, payload);
            assertEquals(payload, ClientboundPlayerViewPayload.STREAM_CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }
    @Test void malformedCountsAndValuesFailBeforeAllocationOrRendering() {
        for (int count : new int[]{-1, 65, Integer.MAX_VALUE}) {
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                buffer.writeResourceLocation(DIMENSION); buffer.writeUUID(UUID.randomUUID());
                buffer.writeBoolean(false); buffer.writeVarInt(count);
                assertThrows(IllegalArgumentException.class, () -> ClientboundPlayerViewPayload.STREAM_CODEC.decode(buffer));
            } finally { buffer.release(); }
        }
        assertThrows(IllegalArgumentException.class, () -> new ClientboundPlayerViewPayload(
                DIMENSION, UUID.randomUUID(), true, List.of(glow(0, 0))));
        assertThrows(IllegalArgumentException.class, () -> new Entry("glow", "glow", "", Double.NaN, true, 0, 0, "view", 2, false));
        assertThrows(IllegalArgumentException.class, () -> new Entry("glow", "glow", "", 0, true, 0, 0, "view", Double.POSITIVE_INFINITY, false));
        assertThrows(IllegalArgumentException.class, () -> glow(0x1000000, 0));
        assertThrows(IllegalArgumentException.class, () -> new Entry("value:SAN", "value", "", 0, true, 0, 0, "loaded", 0, false));
        assertThrows(IllegalArgumentException.class, () -> new Entry("value:reality:san", "glow", "", 0, true, 0, 0, "loaded", 0, false));
        assertThrows(IllegalArgumentException.class, () -> new Entry("glow", "glow", "a".repeat(129), 0, true, 0, 0, "loaded", 0, false));
    }
    @Test void highestPriorityWinsAndATieDoesNotFallBackToWeakerRules() {
        var weak = glow(0xffffff, 1); var red = glow(0xff0000, 2); var blue = glow(0x0000ff, 2);
        assertEquals(red, PlayerViewSelection.select(List.of(weak, red), e -> true).get("glow"));
        assertTrue(PlayerViewSelection.select(List.of(red, blue, weak), e -> true).isEmpty());
        assertTrue(PlayerViewSelection.select(List.of(weak, blue, red), e -> true).isEmpty());
        var winner = glow(0x00ff00, 3);
        assertEquals(winner, PlayerViewSelection.select(List.of(red, blue, winner), e -> true).get("glow"));
        assertEquals(red, PlayerViewSelection.select(List.of(red, red), e -> true).get("glow"));
    }
    @Test void eachDisplayedVariableResolvesSeparatelyAfterVisibilityFiltering() {
        var first = new Entry("value:reality:san", "value", "SAN", 20, true, 0xffffff, 2, "view", 0, false);
        var second = new Entry("value:reality:power", "value", "Power", 8, true, 0xffffff, 2, "loaded", 0, false);
        var result = PlayerViewSelection.select(List.of(first, second), e -> !e.range().equals("view"));
        assertEquals(1, result.size()); assertEquals(second, result.get(second.key()));
        var conflict = new Entry(first.key(), "value", "SAN", 21, true, 0xffffff, 2, "view", 0, false);
        assertEquals(List.of(second), PlayerViewSelection.select(List.of(first, conflict, second), e -> true).values().stream().toList());
    }
    @Test void outOfViewHighPriorityDoesNotSuppressEligibleFallbackAndDisabledIsExplicit() {
        var loaded = glow(0x00ff00, 1);
        var view = new Entry("glow", "glow", "", 0, true, 0xff0000, 2, "view", 0, false);
        assertEquals(loaded, PlayerViewSelection.select(List.of(view, loaded), e -> !e.range().equals("view")).get("glow"));
        var disabled = new Entry("glow", "glow", "", 0, false, 0, 3, "loaded", 0, false);
        assertFalse(PlayerViewSelection.select(List.of(view, loaded, disabled), e -> true).get("glow").enabled());
    }
    @Test void skinCarriesOnlySourceIdentityAndRejectsInvalidRenderingScope() {
        var source=UUID.randomUUID();var skin=new Entry("skin","skin","",0,true,0xffffff,2,"loaded",0,false,source);
        var payload=new ClientboundPlayerViewPayload(DIMENSION,UUID.randomUUID(),false,List.of(skin));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());try{ClientboundPlayerViewPayload.STREAM_CODEC.encode(buffer,payload);assertEquals(payload,ClientboundPlayerViewPayload.STREAM_CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());}finally{buffer.release();}
        assertThrows(IllegalArgumentException.class,()->new Entry("skin","skin","",0,true,0,0,"loaded",0,false));
        assertThrows(IllegalArgumentException.class,()->new Entry("skin","skin","",0,false,0,0,"loaded",0,false,source));
        assertThrows(IllegalArgumentException.class,()->new Entry("skin","skin","",0,true,0,0,"view",0,false,source));
        var other=new Entry("skin","skin","",0,true,0xffffff,2,"loaded",0,false,UUID.randomUUID());
        assertTrue(PlayerViewSelection.select(List.of(skin,other),e->true).isEmpty());
        assertEquals(skin,PlayerViewSelection.select(List.of(skin,skin),e->true).get("skin"));
    }
}
