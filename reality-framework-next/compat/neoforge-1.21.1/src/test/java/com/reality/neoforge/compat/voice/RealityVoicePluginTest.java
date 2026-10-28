package com.reality.neoforge.compat.voice;

import com.reality.common.creator.media.VoiceControlState;
import com.reality.common.creator.media.VoiceControlState.Policy;
import de.maxhenkel.voicechat.api.*;
import de.maxhenkel.voicechat.api.events.*;
import de.maxhenkel.voicechat.api.packets.MicrophonePacket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.Consumer;
import static org.junit.jupiter.api.Assertions.*;

class RealityVoicePluginTest {
    @AfterEach void clear(){ClientVoiceState.clear();}
    static final class Fake implements InvocationHandler {
        final Map<String,Object> values=new HashMap<>();
        Fake(Object... data){for(int i=0;i<data.length;i+=2)values.put((String)data[i],data[i+1]);}
        <T>T as(Class<T> type){return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},this));}
        @Override public Object invoke(Object proxy,Method method,Object[] args){
            String name=method.getName();if(name.equals("toString"))return "fake";if(name.equals("hashCode"))return System.identityHashCode(proxy);if(name.equals("equals"))return proxy==args[0];
            if(name.equals("setConnected")||name.equals("setDisabled"))fail("Must not enable personal microphone");
            if(name.equals("cancel")){values.put("isCancelled",true);return true;}
            if(name.startsWith("set")){values.put("get"+name.substring(3),args[0]);return null;}
            if(values.containsKey(name))return values.get(name);
            if(method.getReturnType()==boolean.class)return false;
            if(method.getReturnType()==float.class)return 0f;
            if(method.getReturnType()==int.class)return 0;
            return null;
        }
    }
    static VoicechatConnection connection(UUID id){return new Fake("getPlayer",new Fake("getUuid",id).as(ServerPlayer.class)).as(VoicechatConnection.class);}
    static Map<Class<?>,Consumer<Event>> register(RealityVoicePlugin plugin){
        var handlers=new HashMap<Class<?>,Consumer<Event>>();
        var registration=(EventRegistration)Proxy.newProxyInstance(EventRegistration.class.getClassLoader(),new Class<?>[]{EventRegistration.class},(o,m,a)->{assertEquals("registerEvent",m.getName());@SuppressWarnings("unchecked")var handler=(Consumer<Event>)a[1];assertNull(handlers.put((Class<?>)a[0],handler));return null;});
        plugin.registerEvents(registration);return handlers;
    }
    static <T extends Event>void fire(Map<Class<?>,Consumer<Event>> events,Class<T> type,Fake event){assertNotNull(events.get(type),"Concrete event registered: "+type);events.get(type).accept(event.as(type));}
    @Test void concreteApiEventsBlockServerTrafficWithoutChangingPersonalSettings(){
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();var policies=new HashMap<UUID,Policy>();policies.put(a,new Policy(false,true,30d,5d,1,1,null));policies.put(b,new Policy(true,false,null,null,1,1,null));
        var events=register(new RealityVoicePlugin(id->policies.getOrDefault(id,Policy.DEFAULT)));assertFalse(events.containsKey(ClientReceiveSoundEvent.class));
        var mic=new Fake("getSenderConnection",connection(a));fire(events,MicrophonePacketEvent.class,mic);assertEquals(true,mic.values.get("isCancelled"));
        for(Class<? extends SoundPacketEvent<?>> type:List.of(EntitySoundPacketEvent.class,LocationalSoundPacketEvent.class,StaticSoundPacketEvent.class)){
            var sound=new Fake("getSenderConnection",null,"getReceiverConnection",connection(b));fire(events,type,sound);assertEquals(true,sound.values.get("isCancelled"));
        }
        policies.clear();var normal=new Fake("getSenderConnection",connection(a),"getReceiverConnection",connection(b));fire(events,EntitySoundPacketEvent.class,normal);assertNull(normal.values.get("isCancelled"));
    }
    @Test void ordinaryAndWhisperDistanceUseSeparateParameters(){
        var policy=new Policy(true,true,50d,7d,1,1,null);var events=register(new RealityVoicePlugin(id->policy));
        for(boolean whisper:List.of(false,true)){var event=new Fake("getSenderConnection",connection(UUID.randomUUID()),"getPacket",new Fake("isWhispering",whisper).as(MicrophonePacket.class));fire(events,VoiceDistanceEvent.class,event);assertEquals(whisper?7f:50f,event.values.get("getDistance"));}
    }
    @Test void pitchUsesEveryConcreteAudioEventAndDisconnectDropsHistory(){
        var events=register(new RealityVoicePlugin(id->Policy.DEFAULT));ClientVoiceState.set(new ClientVoiceState.State(true,true,1,1,12,-12));
        var data=VoiceAudioProcessorTest.tone(9600);var original=data.clone();
        var mic=new Fake("getRawAudio",data);fire(events,ClientSoundEvent.class,mic);
        assertFalse(Arrays.equals(data,(short[])mic.values.get("getRawAudio")));
        for(Class<? extends ClientReceiveSoundEvent> type:List.of(ClientReceiveSoundEvent.EntitySound.class,ClientReceiveSoundEvent.LocationalSound.class,ClientReceiveSoundEvent.StaticSound.class)){
            UUID id=UUID.randomUUID();var sound=new Fake("getId",id,"getRawAudio",data);fire(events,type,sound);
            assertFalse(Arrays.equals(data,(short[])sound.values.get("getRawAudio")));assertEquals(data.length,((short[])sound.values.get("getRawAudio")).length);
            fire(events,ClientVoicechatConnectionEvent.class,new Fake("isConnected",false));
            var empty=new Fake("getId",id,"getRawAudio",new short[960]);fire(events,type,empty);assertArrayEquals(new short[960],(short[])empty.values.get("getRawAudio"));
        }
        assertArrayEquals(original,data);
    }
    @Test void syntheticPcmCoversEveryReceiveEventAndInputGain(){
        var events=register(new RealityVoicePlugin(id->Policy.DEFAULT));ClientVoiceState.set(new ClientVoiceState.State(true,true,.5,2));
        var input=new Fake("getRawAudio",new short[]{1000});fire(events,ClientSoundEvent.class,input);assertArrayEquals(new short[]{500},(short[])input.values.get("getRawAudio"));
        for(Class<? extends ClientReceiveSoundEvent> type:List.of(ClientReceiveSoundEvent.EntitySound.class,ClientReceiveSoundEvent.LocationalSound.class,ClientReceiveSoundEvent.StaticSound.class)){
            var sound=new Fake("getRawAudio",new short[]{20000});fire(events,type,sound);assertArrayEquals(new short[]{32767},(short[])sound.values.get("getRawAudio"));
        }
        ClientVoiceState.set(new ClientVoiceState.State(false,false,1,1));var muted=new Fake("getRawAudio",new short[]{2000});fire(events,ClientSoundEvent.class,muted);assertArrayEquals(new short[]{0},(short[])muted.values.get("getRawAudio"));
    }
    @Test void zeroMeansUnlimitedAndUnsetDoesNotOverrideVoiceChat(){
        for(Double value:new Double[]{0d,12d,null}){
            var events=register(new RealityVoicePlugin(id->new Policy(true,true,value,value,1,1,null)));
            for(boolean whisper:List.of(false,true)){
                var event=new Fake("getSenderConnection",connection(UUID.randomUUID()),"getPacket",new Fake("isWhispering",whisper).as(MicrophonePacket.class));
                fire(events,VoiceDistanceEvent.class,event);
                assertEquals(value==null?null:value==0?Float.MAX_VALUE:value.floatValue(),event.values.get("getDistance"));
            }
        }
    }
    @Test void privateRoutesFilterEverySoundTypeAndSilenceStillAllowsListening(){
        UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID();var policies=new HashMap<UUID,Policy>();
        policies.put(a,new Policy(true,true,0d,null,1,1,null,List.of(b.toString()),List.of(b.toString())));
        var events=register(new RealityVoicePlugin(id->policies.getOrDefault(id,Policy.DEFAULT)));
        for(Class<? extends SoundPacketEvent<?>> type:List.of(EntitySoundPacketEvent.class,LocationalSoundPacketEvent.class,StaticSoundPacketEvent.class)){
            for(UUID[] pair:List.of(new UUID[]{a,b},new UUID[]{b,a},new UUID[]{a,c},new UUID[]{c,a})){
                var sound=new Fake("getSenderConnection",connection(pair[0]),"getReceiverConnection",connection(pair[1]));fire(events,type,sound);
                assertEquals(Arrays.asList(pair).contains(c)?true:null,sound.values.get("isCancelled"));
            }
            var unknown=new Fake("getSenderConnection",null,"getReceiverConnection",connection(a));fire(events,type,unknown);assertEquals(true,unknown.values.get("isCancelled"));
        }
        policies.put(a,new Policy(false,true,null,null,1,1,null));
        var inbound=new Fake("getSenderConnection",connection(b),"getReceiverConnection",connection(a));fire(events,EntitySoundPacketEvent.class,inbound);assertNull(inbound.values.get("isCancelled"));
        var outbound=new Fake("getSenderConnection",connection(a),"getReceiverConnection",connection(b));fire(events,EntitySoundPacketEvent.class,outbound);assertEquals(true,outbound.values.get("isCancelled"));
        policies.clear();var cleared=new Fake("getSenderConnection",connection(c),"getReceiverConnection",connection(a));fire(events,StaticSoundPacketEvent.class,cleared);assertNull(cleared.values.get("isCancelled"));
    }
    @Test void groupLeaseRestoresOnlyItsOwnSelectionAndDoesNotFightUnlockedManualChoice(){
        UUID player=UUID.randomUUID();var registry=new HashMap<UUID,Group>();Group original=new Fake("getId",UUID.randomUUID()).as(Group.class);registry.put(original.getId(),original);
        var c=new Fake("getGroup",original,"isConnected",true);VoicechatConnection connection=c.as(VoicechatConnection.class);
        var api=(VoicechatServerApi)Proxy.newProxyInstance(VoicechatServerApi.class.getClassLoader(),new Class<?>[]{VoicechatServerApi.class},(o,m,a)->switch(m.getName()){
            case "getConnectionOf" -> connection;
            case "getGroup" -> throw new AssertionError("Missing IDs can yield invalid wrappers in the official API");
            case "getGroups" -> List.copyOf(registry.values());
            case "groupBuilder" -> {var fields=new HashMap<String,Object>();yield Proxy.newProxyInstance(Group.Builder.class.getClassLoader(),new Class<?>[]{Group.Builder.class},(builder,method,args)->{if(method.getName().equals("build")){var group=new Fake("getId",fields.get("setId"),"getName",fields.get("setName")).as(Group.class);registry.put(group.getId(),group);assertEquals(true,fields.get("setHidden"));assertEquals(false,fields.get("setPersistent"));return group;}fields.put(method.getName(),args[0]);return builder;});}
            default -> throw new AssertionError("Unexpected API write "+m.getName());
        });
        var groups=new VoiceGroups(api);var p=new Policy(true,true,null,null,1,1,new VoiceControlState.Group("join","test","NORMAL",false));
        groups.groups(Map.of(player,p),Set.of(player));var applied=(Group)c.values.get("getGroup");assertNotEquals(original.getId(),applied.getId());
        groups.groups(Map.of(),Set.of(player));assertEquals(original,c.values.get("getGroup"));
        groups.groups(Map.of(player,p),Set.of(player));var manual=new Fake("getId",UUID.randomUUID()).as(Group.class);c.values.put("getGroup",manual);groups.groups(Map.of(player,p),Set.of(player));assertSame(manual,c.values.get("getGroup"));groups.groups(Map.of(),Set.of(player));assertSame(manual,c.values.get("getGroup"));
    }
    @Test void groupSelectionReadsFreshConnectionAndToleratesDeletedOriginalGroup(){
        UUID player=UUID.randomUUID();var registry=new HashMap<UUID,Group>();
        Group original=new Fake("getId",UUID.randomUUID()).as(Group.class);registry.put(original.getId(),original);
        Group[] live={original};
        var api=(VoicechatServerApi)Proxy.newProxyInstance(VoicechatServerApi.class.getClassLoader(),new Class<?>[]{VoicechatServerApi.class},(o,m,a)->switch(m.getName()){
            case "getConnectionOf" -> {Group snapshot=live[0];yield Proxy.newProxyInstance(VoicechatConnection.class.getClassLoader(),new Class<?>[]{VoicechatConnection.class},(c,method,args)->switch(method.getName()){
                case "getGroup" -> snapshot;
                case "isConnected" -> true;
                case "setGroup" -> {live[0]=(Group)args[0];yield null;}
                default -> throw new AssertionError(method.getName());
            });}
            case "getGroups" -> List.copyOf(registry.values());
            case "groupBuilder" -> {var fields=new HashMap<String,Object>();yield Proxy.newProxyInstance(Group.Builder.class.getClassLoader(),new Class<?>[]{Group.Builder.class},(builder,method,args)->{
                if(method.getName().equals("build")){var group=new Fake("getId",fields.get("setId")).as(Group.class);registry.put(group.getId(),group);return group;}
                fields.put(method.getName(),args[0]);return builder;
            });}
            default -> throw new AssertionError(m.getName());
        });
        var groups=new VoiceGroups(api);var p=new Policy(true,true,null,null,1,1,new VoiceControlState.Group("join","test","NORMAL",true));
        groups.groups(Map.of(player,p),Set.of(player));assertTrue(groups.locked(player));assertNotSame(original,live[0]);
        registry.remove(original.getId());groups.groups(Map.of(),Set.of(player));assertNull(live[0]);assertFalse(groups.locked(player));
    }
}
