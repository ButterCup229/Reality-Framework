package com.reality.neoforge.entity;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.reality.core.creator.content.EntityNpcInteraction;
import com.reality.core.creator.content.EntityNpcInteraction.*;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Private clickable choices. The server recomputes the selected NPC state and affordability on every click. */
@EventBusSubscriber(modid=RealityMod.MOD_ID)
public final class NpcInteractionRuntime {
    private NpcInteractionRuntime(){}
    private record Session(UUID token,UUID entity,UUID state,EntityNpcInteraction content,Set<Integer> offered,long expires){}
    private static final Map<UUID,Session> sessions=new HashMap<>();
    private static boolean reachable(ServerPlayer player,LivingEntity entity){
        return player.isAlive()&&!player.isSpectator()&&entity.isAlive()&&!entity.isRemoved()&&player.level()==entity.level()
                &&player.canInteractWithEntity(entity,0)&&player.hasLineOfSight(entity);
    }
    private static boolean allows(Gate gate,ServerPlayer player){
        if(gate==null)return true;
        var ref=StudioDataInput.variable(gate.domain(),gate.variable());
        var context=new BlueprintContext(ItemStack.EMPTY,player.level(),player,List.of(ref));
        return gate.allows(context.variable(gate.domain(),VariableId.parse(gate.variable())));
    }
    static UUID open(LivingEntity entity,ServerPlayer player){
        var view=BlueprintEntityRuntime.view(entity,player);
        if(view==null||!view.properties().interactable()||view.properties().interaction()==null||!reachable(player,entity))return null;
        var content=view.properties().interaction();var token=UUID.randomUUID();var offered=new HashSet<Integer>();
        if(!content.greeting().isBlank())player.sendSystemMessage(Component.literal(content.greeting()));
        for(int i=0;i<content.choices().size();i++){
            var choice=content.choices().get(i);if(allows(choice.gate(),player)){offered.add(i);button(player,token,i,Component.literal(choice.label()));}
        }
        for(int n=0;n<content.offers().size();n++){
            var offer=content.offers().get(n);int i=n+content.choices().size();
            if(allows(offer.gate(),player)){
                offered.add(i);
                button(player,token,i,Component.empty().append(item(offer.cost()).getDescription()).append(" ×"+offer.costCount()+" → ")
                        .append(item(offer.result()).getDescription()).append(" ×"+offer.resultCount()));
            }
        }
        sessions.remove(player.getUUID());
        if(!offered.isEmpty())sessions.put(player.getUUID(),new Session(token,entity.getUUID(),view.selected().stateId(),content,Set.copyOf(offered),player.level().getGameTime()+1200));
        return token;
    }
    private static Item item(String key){return BuiltInRegistries.ITEM.get(ResourceLocation.parse(key));}
    private static void button(ServerPlayer player,UUID token,int index,Component name){
        var action=new ClickEvent(ClickEvent.Action.RUN_COMMAND,"/realitynpc choose "+token+" "+index);
        player.sendSystemMessage(Component.literal("› ").append(name).withStyle(s->s.withColor(ChatFormatting.AQUA).withClickEvent(action)));
    }
    @SubscribeEvent public static void register(RegisterCommandsEvent event){
        event.getDispatcher().register(Commands.literal("realitynpc").then(Commands.literal("choose")
                .then(Commands.argument("conversation",UuidArgument.uuid()).then(Commands.argument("option",IntegerArgumentType.integer(0,63))
                        .executes(ctx->choose(ctx.getSource().getPlayerOrException(),UuidArgument.getUuid(ctx,"conversation"),IntegerArgumentType.getInteger(ctx,"option"))?1:0)))));
    }
    static boolean choose(ServerPlayer player,UUID token,int index){
        var key=player.getUUID();var session=sessions.get(key);
        if(session==null||!session.token().equals(token)||!session.offered().contains(index))return false;
        sessions.remove(key);
        if(player.level().getGameTime()>session.expires()||!(player.serverLevel().getEntity(session.entity()) instanceof LivingEntity entity)||!reachable(player,entity))
            return message(player,"互动已结束，请重新靠近并右键。");
        var view=BlueprintEntityRuntime.view(entity,player);
        if(view==null||!view.properties().interactable()||!Objects.equals(session.state(),view.selected().stateId())
                ||!session.content().equals(view.properties().interaction())||!com.reality.common.entity.EntityRuleResolver.interactionAllowed(EntityRealityService.resolve(entity,player)))
            return message(player,"这个生物的互动条件已改变。");
        var content=session.content();
        if(index<content.choices().size()){
            var choice=content.choices().get(index);if(!allows(choice.gate(),player))return message(player,"对话条件已改变。");
            player.sendSystemMessage(Component.literal(choice.reply()));return true;
        }
        var offer=content.offers().get(index-content.choices().size());
        if(!allows(offer.gate(),player))return message(player,"交易条件已改变。");
        if(!exchange(player,offer))return message(player,"交易需要足够的付款物品和背包空间。");
        player.sendSystemMessage(Component.literal("交易完成。"));return true;
    }
    private static boolean message(ServerPlayer player,String text){player.sendSystemMessage(Component.literal(text));return false;}
    /** Stage main inventory slots together. Payment and output either both fit or neither slot set is touched. */
    static boolean exchange(ServerPlayer player,Offer offer){
        var slots=player.getInventory().items;var after=new ArrayList<ItemStack>(slots.size());
        for(var stack:slots)after.add(stack.copy());
        var cost=new ItemStack(item(offer.cost()));var result=new ItemStack(item(offer.result()));
        if(cost.isEmpty()||result.isEmpty())return false;
        int remaining=offer.costCount();
        for(var stack:after)if(remaining>0&&ItemStack.isSameItemSameComponents(stack,cost)){
            int take=Math.min(remaining,stack.getCount());stack.shrink(take);remaining-=take;
        }
        if(remaining>0)return false;
        remaining=offer.resultCount();
        for(var stack:after)if(remaining>0&&!stack.isEmpty()&&ItemStack.isSameItemSameComponents(stack,result)){
            int add=Math.min(remaining,Math.max(0,stack.getMaxStackSize()-stack.getCount()));stack.grow(add);remaining-=add;
        }
        for(int i=0;i<after.size()&&remaining>0;i++)if(after.get(i).isEmpty()){
            int add=Math.min(remaining,result.getMaxStackSize());after.set(i,result.copyWithCount(add));remaining-=add;
        }
        if(remaining>0)return false;
        for(int i=0;i<after.size();i++)if(!ItemStack.matches(slots.get(i),after.get(i)))slots.set(i,after.get(i));
        player.getInventory().setChanged();player.containerMenu.broadcastChanges();return true;
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){if(!event.getEntity().level().isClientSide())sessions.remove(event.getEntity().getUUID());}
    @SubscribeEvent public static void stop(ServerStoppedEvent event){sessions.clear();}
}
