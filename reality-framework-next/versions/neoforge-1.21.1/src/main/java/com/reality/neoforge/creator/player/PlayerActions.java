package com.reality.neoforge.creator.player;

import com.reality.core.creator.player.CanvasPlayerBehavior.Action;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Current permissions. Never modifies speed, abilities, inventory or a stored eligibility flag. */
public final class PlayerActions {
    public static boolean canMove(Player player){return PlayerContacts.allowed(player,Action.MOVE,"",null);}
    public static boolean canJump(Player player){return PlayerContacts.allowed(player,Action.JUMP,"",null);}
    public static boolean canSprint(Player player){return PlayerContacts.allowed(player,Action.SPRINT,"",null);}
    public static boolean canSneak(Player player){return PlayerContacts.allowed(player,Action.SNEAK,"",null);}
    public static boolean canUse(Player player,ItemStack stack){return allowsItem(player,Action.USE_ITEM,stack);}
    public static boolean canDrop(Player player,ItemStack stack){return stack.isEmpty()||allowsItem(player,Action.DROP_ITEM,stack);}
    /** Predict the actual action before starting a session; Blueprint's idle EAT is only a fallback. */
    public static boolean canStartUse(Player player,ItemStack stack,net.minecraft.world.InteractionHand hand){
        if(!canUse(player,stack))return false;
        var animation=stack.getItem() instanceof com.reality.neoforge.item.blueprint.BlueprintItem&&player!=null
                ?com.reality.neoforge.item.blueprint.BlueprintItem.startUseAnimation(stack,player,hand):stack.getUseAnimation();
        return allowsAnimation(player,stack,animation);
    }
    public static boolean canContinueUse(Player player,ItemStack stack){
        if(!canUse(player,stack))return false;
        return allowsAnimation(player,stack,stack.getUseAnimation());
    }
    private static boolean allowsAnimation(Player player,ItemStack stack,net.minecraft.world.item.UseAnim animation){
        return switch(animation){
            case EAT -> allowsItem(player,Action.EAT_ITEM,stack);
            case DRINK -> allowsItem(player,Action.DRINK_ITEM,stack);
            default -> true;
        };
    }
    /** Placed food has no item-use animation. Apply its eating gate to the food, not the held tool. */
    public static boolean canEatBlock(Player player,net.minecraft.world.level.block.state.BlockState food){
        return player==null||PlayerContacts.allowed(player,Action.EAT_ITEM,
                BuiltInRegistries.ITEM.getKey(food.getBlock().asItem()).toString(),null);
    }
    public static boolean canInteract(Player player,net.minecraft.world.entity.Entity entity){
        return PlayerContacts.allowed(player,Action.INTERACT_ENTITY,BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString(),entity);
    }
    public static boolean canInteractBlock(Player player,net.minecraft.world.level.BlockGetter level,net.minecraft.core.BlockPos pos){
        return PlayerContacts.canUseBlock(player,level,pos,false)
                &&PlayerContacts.allowed(player,Action.INTERACT_BLOCK,BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString(),null);
    }
    public static boolean canPlace(Player player,net.minecraft.world.level.block.Block block){
        return player==null||PlayerContacts.allowed(player,Action.PLACE_BLOCK,BuiltInRegistries.BLOCK.getKey(block).toString(),null);
    }
    private static boolean allowsItem(Player player,Action action,ItemStack stack){
        return player==null||PlayerContacts.allowed(player,action,BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),null);
    }
    /** Do not mistake flight, swimming, climbing or existing upward knockback for a ground jump. */
    public static boolean groundJump(Player player,double requestedY,boolean requestedOnGround){
        return player.onGround()&&!requestedOnGround&&requestedY>player.getY()+1.0E-6
                &&!player.getAbilities().flying&&!player.isFallFlying()&&!player.isInWater()&&!player.isInLava()
                &&!player.onClimbable()&&player.getDeltaMovement().y<=0.0;
    }
    private PlayerActions(){}
}
