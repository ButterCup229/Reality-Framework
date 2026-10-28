package com.reality.neoforge.holder;

import com.google.gson.JsonParser;
import com.reality.common.script.javascript.*;
import com.reality.neoforge.RealityMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Supplier;

/** Bridges real native effect instances to the private, monotonic world origin ledger. */
public final class NativeEffectOrigins {
    private static final String NBT="reality:javascript_origin";
    private static volatile Session current;
    private static final class Session {
        final MinecraftServer server;final Path directory;final JavaScriptCausality causality;
        JavaScriptOriginLedger ledger;long lastWarning;
        Session(MinecraftServer server,Path data,JavaScriptCausality causality){this.server=server;this.directory=data.resolve("javascript-origins");this.causality=causality;}
        JavaScriptOriginLedger ledger()throws IOException{if(ledger==null)ledger=new JavaScriptOriginLedger(directory);return ledger;}
    }
    public static void start(MinecraftServer server,Path data,JavaScriptCausality causality){current=new Session(Objects.requireNonNull(server),Objects.requireNonNull(data),Objects.requireNonNull(causality));}
    public static void stop(){current=null;}

    /** Constructed copies retain the source handle even when added by a later native callback. */
    public static void constructed(MobEffectInstance effect){
        var session=current;if(session==null||!session.server.isSameThread())return;
        var origin=session.causality.currentOrigin();if(origin!=null)assign(effect,origin,false);
    }
    public static void copy(MobEffectInstance target,MobEffectInstance source){
        var from=(NativeEffectOriginCarrier)source;assign(target,from.reality$origin(),from.reality$originNeedsRestore());
    }
    private static void assign(MobEffectInstance effect,JavaScriptOrigin origin,boolean restore){
        var carrier=(NativeEffectOriginCarrier)effect;carrier.reality$origin(origin);carrier.reality$originNeedsRestore(restore);
    }
    /** Called before native add hooks; persistence failure rejects before gameplay can escape. */
    public static void adding(LivingEntity target,MobEffectInstance effect){
        var session=session(target);if(session==null)return;
        var carrier=(NativeEffectOriginCarrier)effect;
        if(carrier.reality$origin()==null){var active=session.causality.currentOrigin();if(active!=null)assign(effect,active,false);}
        if(carrier.reality$origin()!=null)resolve(session,effect,true);
    }
    private static Session session(LivingEntity target){
        var session=current;return target.level().isClientSide||session==null||target.getServer()!=session.server||!session.server.isSameThread()?null:session;
    }
    private static JavaScriptOrigin resolve(Session session,MobEffectInstance effect,boolean strict){
        var carrier=(NativeEffectOriginCarrier)effect;var origin=carrier.reality$origin();if(origin==null)return null;
        try{
            var tracked=carrier.reality$originNeedsRestore()?session.ledger().restore(origin.snapshot()):session.ledger().track(origin);
            assign(effect,tracked,false);return tracked;
        }catch(IOException|RuntimeException failure){
            var blocked=new JavaScriptOrigin(new JavaScriptOrigin.Snapshot(origin.snapshot().id(),origin.snapshot().rules(),origin.snapshot().scripts(),true));
            assign(effect,blocked,true);long now=System.currentTimeMillis();
            if(now-session.lastWarning>=5000){session.lastWarning=now;RealityMod.LOGGER.warn("Native status JavaScript origin unavailable; native status continues but derived code is blocked: {}",failure.getMessage());}
            if(strict)throw new IllegalStateException("原生状态的代码来源无法保存或恢复；本次未添加",failure);
            return blocked;
        }
    }
    public static <T>T callback(LivingEntity target,MobEffectInstance effect,Supplier<T> action){
        var session=session(target);if(session==null)return action.get();
        var carrier=(NativeEffectOriginCarrier)effect;if(carrier.reality$origin()==null)return action.get();
        var origin=resolve(session,effect,false);
        try(var ignored=session.causality.enterNative(origin)){return action.get();}
    }
    public static void callback(LivingEntity target,MobEffectInstance effect,Runnable action){callback(target,effect,()->{action.run();return null;});}

    /** Vanilla Details serializes hidden effects directly, so visit the entire native chain explicitly. */
    public static void save(MobEffectInstance effect,CompoundTag tag){
        var visited=Collections.newSetFromMap(new IdentityHashMap<MobEffectInstance,Boolean>());
        while(effect!=null&&visited.add(effect)){
            var carrier=(NativeEffectOriginCarrier)effect;var origin=carrier.reality$origin();
            if(origin!=null)tag.putString(NBT,JavaScriptOriginLedger.encode(origin.snapshot()).toString());
            effect=carrier.reality$hiddenEffect();if(effect==null)break;
            if(!tag.contains("hidden_effect",10))throw new IllegalStateException("Native hidden effect is missing from its saved form");
            tag=tag.getCompound("hidden_effect");
        }
    }
    public static void load(MobEffectInstance effect,CompoundTag tag){
        while(effect!=null){
            // Loading a native snapshot must not inherit the caller's current script cascade.
            assign(effect,null,false);
            if(tag.contains(NBT)){
                try{
                    if(!tag.contains(NBT,8))throw new IllegalArgumentException("INVALID_NATIVE_ORIGIN_TAG");
                    String encoded=tag.getString(NBT);if(encoded.length()>JavaScriptOriginLedger.MAX_BYTES)throw new IllegalArgumentException("NATIVE_ORIGIN_SIZE");
                    assign(effect,new JavaScriptOrigin(JavaScriptOriginLedger.decode(JsonParser.parseString(encoded).getAsJsonObject())),true);
                }catch(RuntimeException invalid){var blocked=JavaScriptOrigin.fresh();blocked.fail();assign(effect,blocked,true);}
            }
            effect=((NativeEffectOriginCarrier)effect).reality$hiddenEffect();if(effect==null)break;tag=tag.getCompound("hidden_effect");
        }
    }
    private NativeEffectOrigins(){}
}
