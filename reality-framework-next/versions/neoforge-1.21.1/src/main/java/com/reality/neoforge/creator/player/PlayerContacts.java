package com.reality.neoforge.creator.player;

import com.reality.core.creator.player.CanvasPlayerBehavior;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.BlockGetter;

/** Pairwise contact gates. Never change noPhysics, size, speed or block collision. */
public final class PlayerContacts {
    static boolean allowed(Player player,CanvasPlayerBehavior.Action action,String id,Entity target){
        if(player instanceof ServerPlayer server)return PlayerBehaviorEvents.allows(server,action,id,target instanceof ServerPlayer p?p:null);
        return !player.level().isClientSide()||((PlayerContactState)player).reality$contactPolicy().allows(action,id,target instanceof Player?target.getUUID():null);
    }
    public static boolean canAttack(Entity source,Entity target){
        var actor=source instanceof Projectile projectile?projectile.getOwner():source;
        return !(actor instanceof Player player)||(allowed(player,CanvasPlayerBehavior.Action.ATTACK_ENTITY,BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).toString(),target)
                &&(!(target instanceof Player)||allowed(player,CanvasPlayerBehavior.Action.HURT_PLAYER,"minecraft:player",target)));
    }
    public static boolean filtersAttack(Entity source){
        var actor=source instanceof Projectile projectile?projectile.getOwner():source;
        if(!(actor instanceof Player player))return false;
        return player instanceof ServerPlayer?PlayerBehaviorEvents.hasRules(CanvasPlayerBehavior.Action.HURT_PLAYER)||PlayerBehaviorEvents.hasRules(CanvasPlayerBehavior.Action.ATTACK_ENTITY)
                :((PlayerContactState)player).reality$contactPolicy().filtered(CanvasPlayerBehavior.Action.HURT_PLAYER)||((PlayerContactState)player).reality$contactPolicy().filtered(CanvasPlayerBehavior.Action.ATTACK_ENTITY);
    }
    public static boolean canCollide(Entity first,Entity second){
        return collisionEnabled(first,second)&&collisionEnabled(second,first);
    }
    private static boolean collisionEnabled(Entity entity,Entity other){
        if(!(entity instanceof Player player))return true;
        if(!allowed(player,CanvasPlayerBehavior.Action.ENTITY_COLLISION,BuiltInRegistries.ENTITY_TYPE.getKey(other.getType()).toString(),other))return false;
        if(other instanceof net.minecraft.world.entity.LivingEntity living&&!(other instanceof Player)){
            if(player instanceof ServerPlayer server){
                var view=com.reality.neoforge.entity.BlueprintEntityRuntime.view(living,server);
                return view==null||!view.properties().passThrough();
            }
            if(player.level().isClientSide())return ClientContact.allows(player,other);
        }
        return true;
    }
    /** Only the local observer's projection may predict this pair; never borrow it for others. */
    private static final class ClientContact {
        static boolean allows(Player player,Entity other){
            if(player!=net.minecraft.client.Minecraft.getInstance().player)return true;
            var view=com.reality.neoforge.client.state.ClientEntityProjectionCache.get(other);
            return view==null||!view.passable();
        }
    }
    public static boolean canUseBlock(Player player,BlockGetter level,BlockPos pos,boolean breaking){
        String id=BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString();
        return allowed(player,CanvasPlayerBehavior.Action.BLOCK_CONTACT,id,null)&&(!breaking||allowed(player,CanvasPlayerBehavior.Action.BREAK_BLOCK,id,null));
    }
    private PlayerContacts(){}
}
