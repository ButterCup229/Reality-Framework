package com.reality.neoforge.network.peek;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import java.util.*;

/** Coordinates refer to loaded sections in the authenticated optical session.
 * Each run is either ordinary terrain (0), or a synchronized block-state ID + 1. */
public final class PeekBuildingSections {
    public static final int BATCH=4;
    public record Request(UUID session,int sequence,List<Long> sections) implements CustomPacketPayload {
        public Request {sections=List.copyOf(sections);if(sequence<1||sections.size()>BATCH)throw new IllegalArgumentException("Invalid peek section request");}
        public static final Type<Request> TYPE=new Type<>(ResourceLocation.parse("reality:peek_buildings_request_v1"));
        public static final StreamCodec<FriendlyByteBuf,Request> CODEC=StreamCodec.of((b,p)->{
            b.writeUUID(p.session);b.writeVarInt(p.sequence);b.writeCollection(p.sections,FriendlyByteBuf::writeLong);
        },b->new Request(b.readUUID(),b.readVarInt(),b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,BATCH),FriendlyByteBuf::readLong)));
        public Type<Request> type(){return TYPE;}
    }
    public record Row(long section,int[] states){}
    public record Reply(UUID session,int sequence,long generation,boolean enabled,List<Row> rows) implements CustomPacketPayload {
        public Reply{rows=List.copyOf(rows);if(sequence<0||generation<1||rows.size()>BATCH)throw new IllegalArgumentException("Invalid peek section reply");}
        public static final Type<Reply> TYPE=new Type<>(ResourceLocation.parse("reality:peek_buildings_reply_v1"));
        public static final StreamCodec<FriendlyByteBuf,Reply> CODEC=StreamCodec.of((b,p)->{
            b.writeUUID(p.session);b.writeVarInt(p.sequence);b.writeVarLong(p.generation);b.writeBoolean(p.enabled);b.writeVarInt(p.rows.size());
            for(var row:p.rows){b.writeLong(row.section);int[] a=row.states;b.writeBoolean(a.length!=0);if(a.length==0)continue;
                if(a.length!=4096)throw new IllegalArgumentException("Invalid peek section size");
                for(int start=0,end;start<a.length;start=end){for(end=start+1;end<a.length&&a[end]==a[start];end++){}b.writeVarInt(end-start);b.writeVarInt(a[start]);}
            }
        },b->{UUID session=b.readUUID();int seq=b.readVarInt();long generation=b.readVarLong();boolean enabled=b.readBoolean();int count=b.readVarInt();
            if(count<0||count>BATCH)throw new IllegalArgumentException("Invalid peek section count");var rows=new ArrayList<Row>(count);
            for(int i=0;i<count;i++){long key=b.readLong();int[] a=b.readBoolean()?new int[4096]:new int[0];
                for(int start=0;start<a.length;){int length=b.readVarInt(),value=b.readVarInt();if(length<1||length>a.length-start||value<0||value>net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.size())throw new IllegalArgumentException("Invalid peek section run");
                    Arrays.fill(a,start,start+length,value);start+=length;}
                rows.add(new Row(key,a));}
            return new Reply(session,seq,generation,enabled,rows);});
        public Type<Reply> type(){return TYPE;}
    }
    private PeekBuildingSections(){}
}
