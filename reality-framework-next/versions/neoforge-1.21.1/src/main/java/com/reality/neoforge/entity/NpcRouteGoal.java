package com.reality.neoforge.entity;

import com.reality.core.creator.content.EntitySharedAbilities.Ai;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

/** Persistent per-body anchor and cursor; ordinary combat goals may interrupt navigation. */
final class NpcRouteGoal extends Goal {
    private static final String KEY="reality:npc_route";
    private final Mob mob;
    private Ai plan;
    private int nextSearch, nextPath;

    NpcRouteGoal(Mob mob){this.mob=mob;setFlags(EnumSet.of(Flag.MOVE));}
    private static CompoundTag progress(Mob mob){
        var data=mob.getPersistentData();var route=data.getCompound(KEY);
        var dimension=mob.level().dimension().location().toString();
        if(!dimension.equals(route.getString("dimension"))){
            route=new CompoundTag();route.putString("dimension",dimension);
            route.putLong("anchor",mob.blockPosition().asLong());data.put(KEY,route);
        }
        return route;
    }
    static boolean inTerritory(Mob mob,Ai ai,BlockPos target){
        if(!ai.mode().equals("guard"))return true;
        var home=BlockPos.of(progress(mob).getLong("anchor"));
        return home.distSqr(target)<=ai.range()*ai.range();
    }
    @Override public boolean canUse(){
        if(mob.isNoAi()||mob.tickCount<nextSearch)return false;
        nextSearch=mob.tickCount+5;plan=EntitySharedAbilityRuntime.ai(mob);
        return plan!=null&&plan.followsRoute()&&mob.getTarget()==null;
    }
    @Override public boolean canContinueToUse(){
        return !mob.isNoAi()&&mob.getTarget()==null&&plan!=null&&plan.equals(EntitySharedAbilityRuntime.ai(mob));
    }
    @Override public void start(){nextPath=0;}
    @Override public void stop(){mob.getNavigation().stop();}
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick(){
        if(mob.tickCount<nextPath)return;
        nextPath=mob.tickCount+10;
        var progress=progress(mob);var target=BlockPos.of(progress.getLong("anchor"));
        int index=0;
        if(plan.mode().equals("patrol")){
            index=Math.floorMod(progress.getInt("next"),plan.route().size());
            var point=plan.route().get(index);target=target.offset(point.x(),point.y(),point.z());
        }
        if(mob.distanceToSqr(target.getX()+.5,target.getY(),target.getZ()+.5)<1.5){
            mob.getNavigation().stop();
            if(plan.mode().equals("patrol"))progress.putInt("next",(index+1)%plan.route().size());
        }else if(mob.level().hasChunkAt(target)){
            mob.getNavigation().moveTo(target.getX()+.5,target.getY(),target.getZ()+.5,plan.speedMultiplier());
        }
    }
    static void capture(Mob mob,Ai ai){if(ai.followsRoute()&&!mob.getPersistentData().contains(KEY))progress(mob);}
}
