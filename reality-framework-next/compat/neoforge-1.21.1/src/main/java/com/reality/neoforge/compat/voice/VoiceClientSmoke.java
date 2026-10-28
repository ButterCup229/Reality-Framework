package com.reality.neoforge.compat.voice;

import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.media.CanvasVoiceAction;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.media.PlayerMediaEvents;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import net.minecraft.client.Minecraft;
import java.util.*;

/** Opt-in isolated client harness, excluded from release. No microphone input or recording. */
public final class VoiceClientSmoke {
    private static int stage, ticks;
    private static volatile boolean applied,restored,pitchApplied;
    private static volatile Throwable failure;
    private static UUID beforeGroup;
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void tick(Minecraft mc)throws Exception{
        if(failure!=null)throw new AssertionError("Voice server smoke failed",failure);
        if(++ticks>1200)throw new AssertionError("Voice smoke timeout at "+stage);
        if(stage==0){
            if(!VoiceControlRuntime.available()||ticks<60)return;
            check(mc.gameDirectory.toPath().toAbsolutePath().normalize().getFileName().toString().equals("run-compat-smoke"),"isolated directory");
            stage=1;mc.getSingleplayerServer().execute(()->{try{
                var api=api();var player=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CompatQA");var connection=api.getConnectionOf(player.getUUID());
                check(connection!=null&&connection.isConnected(),"official voice connection established");check(connection.isDisabled(),"isolated voice audio explicitly disabled");
                beforeGroup=connection.getGroup()==null?null:connection.getGroup().getId();
                apply(player,false);applied=true;
            }catch(Throwable e){failure=e;}});
        }else if(stage==1&&applied&&!ClientVoiceState.get().send()){
            check(!ClientVoiceState.get().receive()&&ClientVoiceState.get().inputGain()==.5&&ClientVoiceState.get().outputGain()==.25,"network policy reached client");
            check(ClientVoiceState.get().inputPitch()==12&&ClientVoiceState.get().outputPitch()==-12,"both signed pitch fields survived rule output and payload");
            var plugins=de.maxhenkel.voicechat.plugins.ClientPluginManager.instance();
            check(Arrays.equals(new short[960],plugins.onClientSound(tone(0,960),false)),"synthetic microphone audio stays muted with pitch configured");
            check(Arrays.equals(new short[960],plugins.onReceiveStaticClientSound(UUID.randomUUID(),tone(0,960))),"synthetic incoming audio stays muted with pitch configured");
            stage=2;mc.getSingleplayerServer().execute(()->{try{
                var player=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CompatQA");var connection=api().getConnectionOf(player.getUUID());
                check(!VoiceControlRuntime.policy(player.getUUID()).send(),"server authoritative sending block");
                check(connection.getGroup()!=null&&connection.getGroup().getName().equals("Reality · QA"),"official group API applied");
                check(connection.isDisabled(),"rule did not enable personal voice");apply(player,true);pitchApplied=true;
            }catch(Throwable e){failure=e;}});
        }else if(stage==2&&pitchApplied&&ClientVoiceState.get().send()&&ClientVoiceState.get().receive()){
            check(ClientVoiceState.get().inputGain()==1&&ClientVoiceState.get().outputGain()==1,"second policy reached client");
            verifySyntheticPitch();stage=3;
            mc.getSingleplayerServer().execute(()->{try{
                var player=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CompatQA");
                check(api().getConnectionOf(player.getUUID()).isDisabled(),"synthetic event checks never activated personal voice");
                VoiceControlRuntime.stopSource("objects");restored=true;
            }catch(Throwable e){failure=e;}});
        }else if(stage==3&&restored&&ClientVoiceState.get().equals(ClientVoiceState.DEFAULT)){
            var plugins=de.maxhenkel.voicechat.plugins.ClientPluginManager.instance();var dry=tone(0,960);
            check(plugins.onClientSound(dry,false)==dry&&plugins.onReceiveStaticClientSound(UUID.randomUUID(),dry)==dry,"source removal restores bit-exact zero-copy original voice");
            stage=4;mc.getSingleplayerServer().execute(()->{try{
                var player=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CompatQA");var connection=api().getConnectionOf(player.getUUID());var actual=connection.getGroup()==null?null:connection.getGroup().getId();
                check(Objects.equals(beforeGroup,actual),"group restored after source stopped");check(connection.isDisabled(),"personal disabled retained");
                RealityMod.LOGGER.info("VOICE_RULE_CLIENT_PASS official plugin discovery; transactional rule output; server mute and client gain/pitch snapshot; official hidden group join/restore; source cleanup; personal voice remains disabled; synthetic PCM only, no real speech tested");
                mc.execute(mc::stop);
            }catch(Throwable e){failure=e;}});
        }
    }
    private static void apply(net.minecraft.server.level.ServerPlayer player,boolean enabled){
        var config=new CanvasVoiceAction(false,enabled?"allow":"deny",enabled?"allow":"deny",12d,3d,enabled?1d:.5,enabled?1d:.25,
                "join","QA","ISOLATED",true,List.of(),List.of(),12d,-12d);
        var media=new CanvasMediaAction("voice","","","replace","qa",0,false,0,0,100,100,1,"cover",30,null,config);
        var effect=new CanvasEventProgram.Effect("media",VariableDomain.PLAYER,null,0,5,null,"qa",null,null,null,null,null,null,null,media);
        PlayerMediaEvents.plan(player,List.of(effect),null).apply();
    }
    private static void verifySyntheticPitch(){
        var plugins=de.maxhenkel.voicechat.plugins.ClientPluginManager.instance();
        UUID entityChannel=UUID.randomUUID(),locationChannel=UUID.randomUUID(),staticChannel=UUID.randomUUID(),entity=UUID.randomUUID();
        short[][] output=new short[4][48000];
        for(int frame=0;frame<50;frame++){
            var pcm=tone(frame*960,960);var before=pcm.clone();
            short[][] changed={plugins.onClientSound(pcm,false),plugins.onReceiveEntityClientSound(entityChannel,entity,pcm,false,32),
                    plugins.onReceiveLocationalClientSound(locationChannel,pcm,net.minecraft.world.phys.Vec3.ZERO,32),plugins.onReceiveStaticClientSound(staticChannel,pcm)};
            check(Arrays.equals(before,pcm),"official plugin chain does not mutate caller PCM");
            for(int channel=0;channel<4;channel++){check(changed[channel].length==960,"no duration change or audio queue growth");System.arraycopy(changed[channel],0,output[channel],frame*960,960);}
        }
        double[] frequencies=new double[4];
        for(int channel=0;channel<4;channel++){
            frequencies[channel]=frequency(output[channel]);check(Math.abs(frequencies[channel]-(channel==0?880:220))<1,"real registered plugin shifts the expected frequency");
        }
        check(Arrays.equals(new short[960],plugins.onReceiveEntityClientSound(UUID.randomUUID(),UUID.randomUUID(),new short[960],false,32)),"new speaker cannot hear the previous speaker's history");
        RealityMod.LOGGER.info("VOICE_PITCH_CLIENT_PASS official ClientPluginManager; 50x960-sample packets per event type; frequencies={} expected=[880,220,220,220]; speaker isolation; unchanged input/length; no microphone capture or audio playback",Arrays.toString(frequencies));
    }
    private static short[] tone(int start,int length){var pcm=new short[length];for(int i=0;i<length;i++)pcm[i]=(short)Math.round(12000*Math.sin(2*Math.PI*440*(start+i)/48000));return pcm;}
    private static double frequency(short[] pcm){
        int count=0;double first=0,last=0;
        for(int i=4801;i<pcm.length;i++)if(pcm[i-1]<=0&&pcm[i]>0){double at=i-1+(-pcm[i-1]/(double)(pcm[i]-pcm[i-1]));if(count++==0)first=at;last=at;}
        check(count>10,"audible-frequency test signal survives");return (count-1)*48000/(last-first);
    }
    private static VoicechatServerApi api()throws Exception{
        var adapter=VoiceControlRuntime.class.getDeclaredField("adapter");adapter.setAccessible(true);var current=adapter.get(null);
        var api=VoiceGroups.class.getDeclaredField("api");api.setAccessible(true);return (VoicechatServerApi)api.get(current);
    }
    private VoiceClientSmoke(){}
}
