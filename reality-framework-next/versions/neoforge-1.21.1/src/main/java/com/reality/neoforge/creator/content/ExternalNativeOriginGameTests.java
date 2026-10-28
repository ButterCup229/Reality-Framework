package com.reality.neoforge.creator.content;

import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.reality.common.script.javascript.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.holder.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

/** Actual native instances, hidden chains, persistence and later native damage callbacks. */
@GameTestHolder("reality") @PrefixGameTestTemplate(false)
public final class ExternalNativeOriginGameTests {
    private static Fixture active;
    @AfterBatch(batch="external_native_origin_damage") public static void cleanDamage(net.minecraft.server.level.ServerLevel ignored){if(active!=null)active.close();}
    @AfterBatch(batch="external_native_origin_hidden") public static void cleanHidden(net.minecraft.server.level.ServerLevel ignored){if(active!=null)active.close();}
    @AfterBatch(batch="external_native_origin_corrupt") public static void cleanCorrupt(net.minecraft.server.level.ServerLevel ignored){if(active!=null)active.close();}
    private static void check(boolean condition,String message){if(!condition)throw new GameTestAssertException(message);}
    private static NativeEffectOriginCarrier carrier(MobEffectInstance effect){return (NativeEffectOriginCarrier)effect;}
    private static final class Fixture implements AutoCloseable {
        final GameTestHelper h;final Path original,data;final JavaScriptCausality causality=new JavaScriptCausality();
        final List<LivingEntity> entities=new ArrayList<>();final List<Object> listeners=new ArrayList<>();boolean closed;
        Fixture(GameTestHelper h){
            this.h=h;original=RealityMod.getInstance().getPathProvider().resolveWorldPaths(h.getLevel().getServer()).dataDir();data=original.resolve("native-origin-qa-"+UUID.randomUUID());active=this;
            ExternalRuleService.start(h.getLevel().getServer(),data);NativeEffectOrigins.start(h.getLevel().getServer(),data,causality);
        }
        LivingEntity cow(int x){var entity=h.spawn(EntityType.COW,new net.minecraft.core.BlockPos(x,2,1));entity.setNoAi(true);entity.setNoGravity(true);entities.add(entity);return entity;}
        JavaScriptOrigin apply(LivingEntity target,net.minecraft.core.Holder<MobEffect> type,int duration,int amplifier){
            var cascade=causality.claim(UUID.randomUUID(),UUID.randomUUID(),List.of(UUID.randomUUID()));
            causality.wrap(cascade,()->target.addEffect(new MobEffectInstance(type,duration,amplifier))).run();return carrier(target.getEffect(type)).reality$origin();
        }
        void listen(Consumer<LivingDamageEvent.Post> listener){listeners.add(listener);NeoForge.EVENT_BUS.addListener(listener);}
        void listenExpiry(Consumer<net.neoforged.neoforge.event.entity.living.MobEffectEvent.Expired> listener){listeners.add(listener);NeoForge.EVENT_BUS.addListener(listener);}
        void listenRemoval(Consumer<net.neoforged.neoforge.event.entity.living.MobEffectEvent.Remove> listener){listeners.add(listener);NeoForge.EVENT_BUS.addListener(listener);}
        void done(String marker){RealityMod.LOGGER.info(marker);close();h.succeed();}
        @Override public void close(){if(closed)return;closed=true;if(active==this)active=null;try{for(var listener:listeners)NeoForge.EVENT_BUS.unregister(listener);for(var entity:entities)entity.discard();}finally{ExternalRuleService.start(h.getLevel().getServer(),original);}}
    }
    @GameTest(template="empty",batch="external_native_origin_damage",timeoutTicks=110)
    public static void later_poison_wither_harm_keep_origin_and_actor_partition(GameTestHelper h){
        var f=new Fixture(h);
        try{
            var poison=f.cow(1);var wither=f.cow(2);var harm=f.cow(3);
            var expected=new HashMap<UUID,JavaScriptOrigin>();var damages=new HashMap<UUID,Integer>();var successful=new HashMap<UUID,Integer>();
            var expirations=new HashSet<UUID>();
            var childRule=UUID.randomUUID();var childCode=UUID.randomUUID();
            f.listen(event->{
                var id=event.getEntity().getUUID();var origin=expected.get(id);if(origin==null)return;
                check(f.causality.currentOrigin()==origin,"native damage callback restores the actual originating instance");
                damages.merge(id,1,Integer::sum);
                try{f.causality.claim(id,childRule,List.of(childCode));successful.merge(id,1,Integer::sum);}catch(IllegalStateException cycle){check(successful.getOrDefault(id,0)==1,"only a repeated child is rejected");}
            });
            f.listenExpiry(event->{if(expected.containsKey(event.getEntity().getUUID())){check(f.causality.currentOrigin()==expected.get(event.getEntity().getUUID()),"NeoForge expiry hook retains status source after tick returns");expirations.add(event.getEntity().getUUID());}});
            // The same root is deliberately shared by A/B, so actor partitioning is observable.
            var root=f.causality.claim(UUID.randomUUID(),UUID.randomUUID(),List.of());
            f.causality.wrap(root,()->{
                poison.addEffect(new MobEffectInstance(MobEffects.POISON,50,0));wither.addEffect(new MobEffectInstance(MobEffects.WITHER,80,0));harm.addEffect(new MobEffectInstance(MobEffects.HARM,1,0));
                for(var entity:List.of(poison,wither,harm))expected.put(entity.getUUID(),f.causality.currentOrigin());
            }).run();
            check(f.causality.currentOrigin()==null,"native add restores its caller context");
            h.runAfterDelay(85,()->{try{
                check(damages.getOrDefault(poison.getUUID(),0)>=2&&damages.getOrDefault(wither.getUUID(),0)>=2&&damages.getOrDefault(harm.getUUID(),0)==1,"actual poison/wither ticks and one instant harm execute");
                for(var entity:List.of(poison,wither,harm))check(successful.getOrDefault(entity.getUUID(),0)==1,"each actual target claims the child once despite shared root");
                check(expirations.size()==3,"each actual native expiration ran within its originating context");
                check(poison.getHealth()<20&&wither.getHealth()<20&&harm.getHealth()<20,"native damage is preserved");
                check(f.causality.currentOrigin()==null,"no native origin leaks between game ticks");
                f.causality.claim(poison.getUUID(),childRule,List.of(childCode));
                f.done("EXTERNAL_NATIVE_ORIGIN_DAMAGE_PASS poison, wither, instant harm, later ticks, player partition and fresh input");
            }catch(Throwable failure){f.close();throw failure;}});
        }catch(Throwable failure){f.close();throw failure;}
    }
    @GameTest(template="empty",batch="external_native_origin_hidden",timeoutTicks=30)
    public static void hidden_copy_promotion_and_stale_nbt_retain_monotonic_origin(GameTestHelper h){
        var f=new Fixture(h);
        try{
            var cow=f.cow(1);var weak=f.apply(cow,MobEffects.DAMAGE_BOOST,100,0);var strong=f.apply(cow,MobEffects.DAMAGE_BOOST,1,2);var effect=cow.getEffect(MobEffects.DAMAGE_BOOST);
            var removed=new boolean[1];f.listenRemoval(event->{if(event.getEntity()==cow){removed[0]=true;check(f.causality.currentOrigin()==strong,"NeoForge removal hook retains actual instance origin");}});
            check(carrier(effect).reality$origin()==strong&&carrier(carrier(effect).reality$hiddenEffect()).reality$origin()==weak,"strong update preserves weak origin in hidden chain");
            check(carrier(new MobEffectInstance(effect)).reality$origin()==strong,"copy constructor preserves source");
            effect.update(new MobEffectInstance(MobEffects.DAMAGE_BOOST,1,2,false,false,false));check(carrier(effect).reality$origin()==strong,"particle-only update does not seize source");
            var saved=(CompoundTag)effect.save();var actor=UUID.randomUUID();var claimed=UUID.randomUUID();strong.claim(actor,claimed,List.of());
            var loaded=MobEffectInstance.load(saved.copy());check(loaded!=null,"native NBT loads");
            NativeEffectOrigins.callback(cow,loaded,()->{
                check(f.causality.currentOrigin()==strong,"stale NBT resolves authoritative live origin");
                boolean blocked=false;try{f.causality.claim(actor,claimed,List.of());}catch(IllegalStateException expected){blocked=true;}check(blocked,"old saved NBT cannot erase newer visited rule");
            });
            loaded.tick(cow,()->{});check(loaded.getAmplifier()==0&&carrier(loaded).reality$origin().snapshot().id().equals(weak.snapshot().id()),"hidden promotion restores the weak effect source");
            NativeEffectOrigins.callback(cow,loaded,()->check(f.causality.currentOrigin()==weak,"next native callback uses promoted source"));
            loaded.update(new MobEffectInstance(MobEffects.DAMAGE_BOOST,200,0));check(carrier(loaded).reality$origin()==null,"independent vanilla replacement starts a genuinely independent source");
            cow.removeEffect(MobEffects.DAMAGE_BOOST);check(removed[0],"actual native removal hook fired");
            f.done("EXTERNAL_NATIVE_ORIGIN_HIDDEN_PASS copy, strong/weak chain, cosmetic refresh, native NBT, stale snapshot and promotion");
        }finally{f.close();}
    }
    @GameTest(template="empty",batch="external_native_origin_corrupt",timeoutTicks=30)
    public static void missing_origin_ledger_blocks_derived_code_but_native_damage_remains(GameTestHelper h)throws Exception{
        var f=new Fixture(h);
        try{
            var cow=f.cow(1);var origin=f.apply(cow,MobEffects.HARM,1,0);var saved=(CompoundTag)cow.getEffect(MobEffects.HARM).save();cow.removeEffect(MobEffects.HARM);
            // Isolated QA record only: reopen removes the live weak cache, reproducing world reload.
            Files.delete(f.data.resolve("javascript-origins").resolve(origin.snapshot().id()+".json"));
            NativeEffectOrigins.start(h.getLevel().getServer(),f.data,f.causality);
            var loaded=MobEffectInstance.load(saved);check(loaded!=null,"native effect still loads after missing private ledger");
            var observed=new boolean[1];f.listen(event->{if(event.getEntity()!=cow)return;observed[0]=true;check(f.causality.currentOrigin()!=null&&!f.causality.currentOrigin().valid(),"missing origin is failed rather than a fresh root");boolean blocked=false;try{f.causality.claim(cow.getUUID(),UUID.randomUUID(),List.of());}catch(IllegalStateException expected){blocked=true;}check(blocked,"derived code cannot run with missing ledger");});
            loaded.tick(cow,()->{});check(observed[0]&&cow.getHealth()<20,"native harm continues even when derived code is blocked");
            f.done("EXTERNAL_NATIVE_ORIGIN_CORRUPT_PASS missing ledger fails closed for JS while native damage continues");
        }finally{f.close();}
    }
}
