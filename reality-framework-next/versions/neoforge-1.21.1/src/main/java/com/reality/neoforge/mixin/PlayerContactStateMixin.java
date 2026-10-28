package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerContactState;
import com.reality.neoforge.creator.player.PlayerBehaviorPolicy;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
public abstract class PlayerContactStateMixin implements PlayerContactState {
    @Unique private static final EntityDataAccessor<Byte> reality$contact=SynchedEntityData.defineId(Player.class,EntityDataSerializers.BYTE);
    @Unique private static final EntityDataAccessor<CompoundTag> reality$policy=SynchedEntityData.defineId(Player.class,EntityDataSerializers.COMPOUND_TAG);
    @Unique private CompoundTag reality$lastPolicyTag;
    @Unique private PlayerBehaviorPolicy reality$cachedPolicy=PlayerBehaviorPolicy.OPEN;
    @Inject(method="defineSynchedData",at=@At("TAIL"))
    private void reality$defineContact(SynchedEntityData.Builder builder,CallbackInfo ci){builder.define(reality$contact,(byte)0);builder.define(reality$policy,new CompoundTag());}
    @Override public int reality$contactFlags(){return ((Player)(Object)this).getEntityData().get(reality$contact);}
    @Override public void reality$contactFlags(int flags){
        var player=(Player)(Object)this;
        if(!player.level().isClientSide())player.getEntityData().set(reality$contact,(byte)(flags&3));
    }
    @Override public PlayerBehaviorPolicy reality$contactPolicy(){
        var tag=((Player)(Object)this).getEntityData().get(reality$policy);
        if(tag!=reality$lastPolicyTag){reality$cachedPolicy=PlayerBehaviorPolicy.fromTag(tag);reality$lastPolicyTag=tag;}
        return reality$cachedPolicy;
    }
    @Override public void reality$contactPolicy(PlayerBehaviorPolicy policy){
        var player=(Player)(Object)this;if(!player.level().isClientSide())player.getEntityData().set(reality$policy,policy.toTag());
    }
}
