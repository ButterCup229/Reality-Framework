package com.reality.neoforge.command;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.variables.VariableCommandValues;
import com.reality.common.creator.variables.VariableInspection;
import com.reality.core.holder.TemporaryModifier;
import com.reality.core.holder.VariableHolder;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.holder.TemporaryModifierData;
import com.reality.neoforge.item.blueprint.BlueprintBlockEntity;
import com.reality.neoforge.item.blueprint.BlueprintItem;
import com.reality.neoforge.item.blueprint.BlueprintStacks;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.component.CustomData;
import java.util.*;
import java.util.function.Supplier;

/** Extends the existing read tree without changing legacy query syntax or permissions. */
final class ValueMutationCommands {
    private ValueMutationCommands() {}
    private record Snapshot(Map<VariableId,Double> base, Map<VariableId,Double> effective) {}
    @FunctionalInterface private interface Save { void run() throws Exception; }
    @FunctionalInterface private interface TargetResolver { Target get(CommandContext<CommandSourceStack> context) throws CommandSyntaxException; }
    private record Target(String label, Supplier<Snapshot> read, Supplier<VariableHolder> write, Save save) {}

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        var root=ValueQueryCommands.tree();
        root.then(attach(Commands.literal("world"),VariableDomain.WORLD,c->world(c.getSource())));
        for(var domain:List.of(VariableDomain.PLAYER,VariableDomain.ITEM)) {
            String name=domain==VariableDomain.PLAYER?"player":"item";
            root.then(Commands.literal(name).then(attach(Commands.argument("player",EntityArgument.player()),domain,
                    c->domain==VariableDomain.PLAYER?player(EntityArgument.getPlayer(c,"player")):item(EntityArgument.getPlayer(c,"player")))));
        }
        root.then(Commands.literal("entity").then(attach(Commands.argument("entity",EntityArgument.entity()),VariableDomain.ENTITY,ValueMutationCommands::entity)
                .executes(c->read(c,VariableDomain.ENTITY,ValueMutationCommands::entity,""))));
        root.then(Commands.literal("block").then(attach(Commands.argument("pos",BlockPosArgument.blockPos()),VariableDomain.BLOCK,ValueMutationCommands::block)
                .executes(c->read(c,VariableDomain.BLOCK,ValueMutationCommands::block,""))));
        return root;
    }

    private static <T extends ArgumentBuilder<CommandSourceStack,T>> T attach(T node,VariableDomain domain,TargetResolver resolver) {
        node.then(Commands.literal("get").executes(c->read(c,domain,resolver,""))
                .then(variable(domain).executes(c->read(c,domain,resolver,StringArgumentType.getString(c,"variable")))));
        for(String operation:List.of("set","add")) node.then(Commands.literal(operation)
                .then(variable(domain).then(Commands.argument("value",DoubleArgumentType.doubleArg())
                        .executes(c->edit(c,domain,resolver,operation,DoubleArgumentType.getDouble(c,"value"))))));
        node.then(Commands.literal("remove").then(variable(domain).executes(c->edit(c,domain,resolver,"remove",0))));
        return node;
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack,String> variable(VariableDomain domain) {
        return Commands.argument("variable",StringArgumentType.string()).suggests((c,builder)->{
            var names=new TreeSet<String>();
            for(var d:RealityMod.getInstance().getPlayerStateManager().getVariableRegistry().all())
                if(VariableCommandValues.accepts(d,domain)){names.add(d.displayName());names.add(d.id().toString());}
            String prefix=builder.getRemainingLowerCase();
            if(prefix.startsWith("\""))prefix=prefix.substring(1);
            for(String name:names)if(name.toLowerCase(Locale.ROOT).startsWith(prefix))
                builder.suggest(StringArgumentType.escapeIfRequired(name));
            return builder.buildFuture();
        });
    }

    private static int read(CommandContext<CommandSourceStack> context,VariableDomain domain,TargetResolver resolver,String query) throws CommandSyntaxException {
        try {
            var target=resolver.get(context);var snapshot=target.read().get();
            var rows=VariableInspection.read(RealityMod.getInstance().getPlayerStateManager().getVariableRegistry().all(),domain,snapshot.base(),snapshot.effective(),query);
            context.getSource().sendSuccess(()->Component.literal("[Reality] "+target.label()+" · "+rows.size()+" 项数值（只读）"),false);
            for(var row:rows.stream().limit(64).toList())context.getSource().sendSuccess(()->Component.literal(row.text()),false);
            if(rows.size()>64)context.getSource().sendSuccess(()->Component.literal("仅列出前 64 项，请用 get 加名称或 ID 精确查询。"),false);
            return 1;
        } catch(IllegalArgumentException | IllegalStateException error) { return fail(context.getSource(),error); }
    }

    private static int edit(CommandContext<CommandSourceStack> context,VariableDomain domain,TargetResolver resolver,String operation,double value) throws CommandSyntaxException {
        var source=context.getSource();
        try {
            var mod=RealityMod.getInstance();
            var definition=VariableCommandValues.resolve(mod.getPlayerStateManager().getVariableRegistry().all(),domain,StringArgumentType.getString(context,"variable"));
            var target=resolver.get(context);var before=target.read().get().base().get(definition.id());
            Double after=VariableCommandValues.next(definition,before,operation,value);
            if(Objects.equals(before,after)) {
                source.sendSuccess(()->Component.literal("[Reality] "+target.label()+" · "+definition.displayName()+" 未变化"),false);return 1;
            }
            // Resolve writable holders only after all value/name validation. In particular,
            // queries and invalid item commands cannot allocate UUIDs or split a stack.
            var holder=target.write().get();definition.domain().require(holder.type());
            new CanvasEffectEngine().apply(List.of(new CanvasEffectEngine.Write(holder,definition.id(),before,after)));
            try { target.save().run(); }
            catch(Exception error) {
                RealityMod.LOGGER.error("Value command applied but persistence failed",error);
                source.sendFailure(Component.literal("[Reality] 数值已在游戏中修改，但保存失败；请查看服务器日志，不要重复执行 add。"));return 0;
            }
            String result=after==null?"已移除绑定（没有删除数值定义）":"基础值="+after+"；当前生效值="+holder.effectiveRaw(definition.id()).orElse(after);
            source.sendSuccess(()->Component.literal("[Reality] "+target.label()+" · "+definition.displayName()+"："+result),true);
            return 1;
        } catch(IllegalArgumentException | IllegalStateException error) { return fail(source,error); }
    }
    private static int fail(CommandSourceStack source,RuntimeException error) {source.sendFailure(Component.literal("[Reality] "+error.getMessage()));return 0;}

    private static Target world(CommandSourceStack source) {
        var mod=RealityMod.getInstance();var holder=mod.getHolderBridge().getHolderService().getWorldHolder();
        return new Target("世界（全服共享）",()->snapshot(holder),()->mod.getHolderBridge().ofLevel(source.getLevel()),()->mod.getWorldVariableStorage().save(holder));
    }
    private static Target player(ServerPlayer player) {
        var mod=RealityMod.getInstance();var manager=mod.getPlayerStateManager();
        return new Target("玩家 "+player.getGameProfile().getName(),()->manager.getPlayerStateService().get(player.getUUID())
                .map(s->new Snapshot(s.getAllVariables(),s.effectiveSnapshot())).orElseGet(()->new Snapshot(Map.of(),Map.of())),
                ()->mod.getHolderBridge().ofPlayer(player),()->manager.getPlayerStateService().save(player.getUUID()));
    }
    private static Target item(ServerPlayer player) {
        var stack=player.getMainHandItem();if(stack.isEmpty())throw new IllegalArgumentException("目标玩家的主手没有物品");
        return new Target(player.getGameProfile().getName()+" 的主手物品 "+stack.getHoverName().getString(),()->{
            var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
            return tagged(data,TemporaryModifierData.active(TemporaryModifierData.read(stack)),player.getServer().overworld().getGameTime());
        },()->{
            if(stack.getCount()!=1)throw new IllegalArgumentException("请先手动分出单件物品再修改；整叠未改动");
            if(BlueprintItem.id(stack).isPresent())BlueprintStacks.makeIndividual(stack);
            var holder=RealityMod.getInstance().getHolderBridge().ofItemStack(stack);
            if(holder==null)throw new IllegalArgumentException("此物品不支持独立数值；请使用自定义物品或不可堆叠物品");
            return holder;
        },()->{player.getInventory().setChanged();player.inventoryMenu.broadcastChanges();if(player.containerMenu!=player.inventoryMenu)player.containerMenu.broadcastChanges();});
    }
    private static Target entity(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var entity=EntityArgument.getEntity(context,"entity");
        if(entity instanceof ServerPlayer)throw new IllegalArgumentException("这是玩家，请使用 value player 分区");
        return new Target("生物 "+entity.getName().getString(),()->tagged(entity.getPersistentData(),
                TemporaryModifierData.active(TemporaryModifierData.read(entity.getPersistentData())),entity.level().getGameTime()),
                ()->RealityMod.getInstance().getHolderBridge().ofEntity(entity),()->{});
    }
    private static Target block(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var pos=BlockPosArgument.getLoadedBlockPos(context,"pos");var block=context.getSource().getLevel().getBlockEntity(pos);
        if(!(block instanceof BlueprintBlockEntity holder))throw new IllegalArgumentException("此位置不是具有独立数值的 Reality 自定义方块");
        return new Target("自定义方块 "+pos.toShortString(),()->snapshot(holder),()->holder,holder::setChanged);
    }
    private static Snapshot snapshot(VariableHolder holder) {return new Snapshot(holder.snapshot(),holder.effectiveSnapshot());}
    private static Snapshot tagged(CompoundTag data,List<TemporaryModifier> modifiers,long now) {
        var values=data.getCompound("reality:variables");var base=new LinkedHashMap<VariableId,Double>();var effective=new LinkedHashMap<VariableId,Double>();
        for(String key:values.getAllKeys())if(values.contains(key,Tag.TAG_ANY_NUMERIC)) {
            var id=VariableId.parse(key);double value=values.getDouble(key);
            if(!Double.isFinite(value))throw new IllegalArgumentException("目标存在无效数值："+key);
            base.put(id,value);effective.put(id,TemporaryModifier.value(modifiers,id,value,now));
        }
        return new Snapshot(base,effective);
    }
}
