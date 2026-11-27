package com.reality.neoforge.mixin.client;

import com.mojang.blaze3d.audio.Channel;
import com.reality.neoforge.client.media.ClientGameSoundEffects;
import com.reality.neoforge.client.media.GameSoundFilter;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only MC engine Channels are covered; independent mod audio devices are untouched. */
@Mixin(Channel.class)
public abstract class GameSoundChannelMixin implements com.reality.neoforge.client.media.GameSoundChannel {
    @Shadow @Final private int source;
    @Unique private GameSoundFilter reality$filter;
    @Unique private float reality$baseGain=1;
    @Unique private String reality$category="";
    @Inject(method="<init>",at=@At("RETURN"))
    private void reality$created(CallbackInfo ci){reality$filter=new GameSoundFilter(source);}
    @Override public void reality$category(String category){reality$category=category;reality$update();}
    @ModifyVariable(method="setVolume",at=@At("HEAD"),argsOnly=true)
    private float reality$volume(float gain){
        reality$baseGain=gain;return (float)(gain*ClientGameSoundEffects.current(reality$category).gain());
    }
    @Inject(method={"play","updateStream"},at=@At("HEAD"))
    private void reality$refresh(CallbackInfo ci){
        reality$update();
    }
    @Unique private void reality$update(){
        if(reality$filter!=null)reality$filter.update(reality$baseGain,reality$category);
    }
    @Inject(method="destroy",at=@At("HEAD"))
    private void reality$destroy(CallbackInfo ci){if(reality$filter!=null){reality$filter.release();reality$filter=null;}}
}
