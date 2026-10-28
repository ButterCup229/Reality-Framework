package com.reality.neoforge.creator.variables;

import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.commands.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Runs the real registered Brigadier commands against disposable server objects. */
@GameTestHolder("reality_value_commands_qa") @PrefixGameTestTemplate(false)
public final class ValueCommandsGameTests {
    private static void check(boolean condition,String message){if(!condition)throw new GameTestAssertException(message);}
    private static VariableDefinition definition(String suffix,String name,VariableDomain domain){
        return new VariableDefinition(VariableId.parse("valuecmdqa:"+suffix),name,VariableType.FLOAT,-100,100,7,"",domain,true,true);
    }
    private static final class Output implements CommandSource {
        final List<String> messages=new ArrayList<>();
        public void sendSystemMessage(Component text){messages.add(text.getString());}
        public boolean acceptsSuccess(){return true;}
        public boolean acceptsFailure(){return true;}
        public boolean shouldInformAdmins(){return false;}
        boolean contains(String text){return messages.stream().anyMatch(s->s.contains(text));}
    }
    @GameTest(template="empty",batch="value_commands",timeoutTicks=100)
    public static void scoped_commands_persistence_permissions_and_read_only_queries(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;
        var b=new net.neoforged.neoforge.common.util.FakePlayer(level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"ValueOther"));
        var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var service=mod.getPlayerStateManager().getPlayerStateService();
        var registry=mod.getPlayerStateManager().getVariableRegistry();var bridge=mod.getHolderBridge();
        var p=definition("p","测试理智",VariableDomain.PLAYER);var w=definition("w","测试理智",VariableDomain.WORLD);
        var i=definition("i","物品能量",VariableDomain.ITEM);var e=definition("e","生物能量",VariableDomain.ENTITY);
        var k=definition("b","方块能量",VariableDomain.BLOCK);var spaced=definition("space","有 空格",VariableDomain.WORLD);
        for(var d:List.of(p,w,i,e,k,spaced))registry.register(d);
        var output=new Output();var source=a.createCommandSourceStack().withPermission(2).withSource(output);
        var dispatcher=server.getCommands().getDispatcher();var pig=EntityType.PIG.create(level);
        var pos=h.absolutePos(new net.minecraft.core.BlockPos(1,1,1));
        try{
            service.getOrCreate(a.getUUID());service.getOrCreate(b.getUUID());
            java.util.function.ToIntFunction<String> run=command->{try{return dispatcher.execute("reality value "+command,source);}catch(Exception ex){RealityMod.LOGGER.error("VALUE_COMMAND_QA failed command: {}",command,ex);throw new RuntimeException(command,ex);}};
            check(run.applyAsInt("player")==1&&run.applyAsInt("world")==1,"legacy list queries");
            check(run.applyAsInt("player @s set \"测试理智\" 23.5")==1,"set player by Chinese name");
            var ph=bridge.ofPlayer(a);check(ph.getRaw(p.id()).orElseThrow()==23.5,"player value changed");
            check(!bridge.ofPlayer(b).has(p.id()),"other player's membership unchanged");
            check(service.getStorage().load(a.getUUID(),registry).getAllVariables().get(p.id())==23.5,"player value already saved to disk");
            ph.modifiers(List.of(new TemporaryModifier("valuecmdqa:bonus",p.id().toString(),10,level.getGameTime()+200)));
            check(run.applyAsInt("player @s add \"valuecmdqa:p\" -3.5")==1&&ph.getRaw(p.id()).orElseThrow()==20&&ph.get(p.id())==30,"add edits base and retains temporary modifier");
            output.messages.clear();check(run.applyAsInt("player @s get \"valuecmdqa:p\"")==1&&output.contains("基础值=20.0")&&output.contains("当前生效值=30.0"),"get shows base and effective values");
            check(run.applyAsInt("player @s valuecmdqa:p")==1,"legacy exact player query");
            check(run.applyAsInt("player ValueOther set \"valuecmdqa:p\" 8")==1&&bridge.ofPlayer(b).get(p.id())==8&&ph.get(p.id())==30,"explicit other player target stays isolated");
            check(run.applyAsInt("world set \"valuecmdqa:w\" 1000")==1&&bridge.ofLevel(level).get(w.id())==100,"world set honors maximum");
            check(run.applyAsInt("world add \"valuecmdqa:w\" -25")==1&&bridge.ofLevel(level).get(w.id())==75,"world add");
            var loaded=new SimpleVariableHolder(HolderType.WORLD,"valuecmdqa-loaded");mod.getWorldVariableStorage().load(loaded);
            check(loaded.get(w.id())==75,"world command persisted without shutdown");
            check(run.applyAsInt("world 测试理智")==1&&run.applyAsInt("world get \"valuecmdqa:w\"")==1,"legacy and new world query");
            check(run.applyAsInt("world set \"有 空格\" 4")==1,"quoted spaced name");
            var completion=dispatcher.getCompletionSuggestions(dispatcher.parse("reality value world set ",source)).get().getList();
            check(completion.stream().anyMatch(s->s.getText().equals("\"测试理智\""))&&completion.stream().noneMatch(s->s.getText().contains("valuecmdqa:p")),"Tab quotes names and respects domain");
            for(String partial:List.of("测试","\"测试","valuecmdqa:w")) {
                var choices=dispatcher.getCompletionSuggestions(dispatcher.parse("reality value world set "+partial,source)).get().getList();
                String expected=partial.startsWith("valuecmdqa")?"\"valuecmdqa:w\"":"\"测试理智\"";
                check(choices.stream().anyMatch(s->s.getText().equals(expected)),"Tab works with partially typed name or ID: "+partial);
            }
            registry.register(definition("dup","测试理智",VariableDomain.WORLD));
            check(run.applyAsInt("world set \"测试理智\" 1")==0&&bridge.ofLevel(level).get(w.id())==75,"ambiguous names rejected without mutation");
            check(run.applyAsInt("world set \"valuecmdqa:p\" 1")==0&&run.applyAsInt("world set \"valuecmdqa:unknown\" 1")==0,"cross domain and unknown definition rejected");
            try{dispatcher.execute("reality value world set \"valuecmdqa:w\" 2",source.withPermission(0));throw new GameTestAssertException("permission denied command executed");}
            catch(com.mojang.brigadier.exceptions.CommandSyntaxException expected){}
            try{dispatcher.execute("reality value world get",source.withPermission(0));throw new GameTestAssertException("permission denied query executed");}
            catch(com.mojang.brigadier.exceptions.CommandSyntaxException expected){}
            check(bridge.ofLevel(level).get(w.id())==75,"non OP cannot modify values");
            try{dispatcher.execute("reality value world set \"valuecmdqa:w\" "+"9".repeat(400),source);throw new GameTestAssertException("nonfinite command accepted");}
            catch(com.mojang.brigadier.exceptions.CommandSyntaxException expected){
                check(expected.getType()==com.mojang.brigadier.exceptions.CommandSyntaxException.BUILT_IN_EXCEPTIONS.doubleTooHigh(),"nonfinite number rejected by numeric parser");
            }
            check(bridge.ofLevel(level).get(w.id())==75,"nonfinite command number leaves value unchanged");

            var stack=new ItemStack(Items.DIAMOND_SWORD);a.setItemInHand(InteractionHand.MAIN_HAND,stack);
            var before=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
            check(run.applyAsInt("item")==1&&run.applyAsInt("item @s get \"valuecmdqa:i\"")==1,"old and new item queries");
            check(before.equals(stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag()),"item query does not allocate UUID or modify NBT");
            check(run.applyAsInt("item @s add \"valuecmdqa:i\" 1")==0&&before.equals(stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag()),"missing add rejected before holder creation");
            check(run.applyAsInt("item @s set \"valuecmdqa:i\" 12")==1&&bridge.ofItemStack(stack).get(i.id())==12,"nonstackable item set");
            check(run.applyAsInt("item @s add \"valuecmdqa:i\" -2")==1&&bridge.ofItemStack(stack).get(i.id())==10,"item add");
            check(run.applyAsInt("item @s remove \"valuecmdqa:i\"")==1&&!bridge.ofItemStack(stack).has(i.id()),"item removal");
            var pile=new ItemStack(Items.STONE,16);a.setItemInHand(InteractionHand.MAIN_HAND,pile);
            check(run.applyAsInt("item @s set \"valuecmdqa:i\" 9")==0&&pile.getCount()==16&&!pile.has(DataComponents.CUSTOM_DATA),"stack rejected without split or identity");

            pig.setPos(a.position());level.addFreshEntity(pig);String entity="entity "+pig.getUUID();
            var entityBefore=pig.getPersistentData().copy();check(run.applyAsInt(entity+" get \"valuecmdqa:e\"")==1&&entityBefore.equals(pig.getPersistentData()),"entity query remains read only");
            check(run.applyAsInt(entity+" set \"valuecmdqa:e\" 14")==1&&bridge.ofEntity(pig).get(e.id())==14,"entity set");
            check(run.applyAsInt(entity+" add \"valuecmdqa:e\" -4")==1&&bridge.ofEntity(pig).get(e.id())==10,"entity add");
            var saved=new CompoundTag();pig.saveWithoutId(saved);var reloaded=EntityType.PIG.create(level);reloaded.load(saved);
            check(reloaded.getPersistentData().getCompound("reality:variables").getDouble(e.id().toString())==10,"entity native save contains value");
            check(run.applyAsInt("entity @s set \"valuecmdqa:e\" 1")==0,"entity path cannot edit player");
            check(run.applyAsInt(entity+" remove \"valuecmdqa:e\"")==1&&!bridge.ofEntity(pig).has(e.id()),"entity removal");

            level.setBlock(pos,BlueprintBlocks.BLOCK.get().defaultBlockState(),3);var block=(BlueprintBlockEntity)level.getBlockEntity(pos);
            String blockCommand="block "+pos.getX()+" "+pos.getY()+" "+pos.getZ();
            var blockBefore=block.saveWithFullMetadata(level.registryAccess());
            check(run.applyAsInt(blockCommand+" get \"valuecmdqa:b\"")==1&&blockBefore.equals(block.saveWithFullMetadata(level.registryAccess())),"block query does not allocate identity");
            check(run.applyAsInt(blockCommand+" set \"valuecmdqa:b\" 11")==1&&block.get(k.id())==11,"block set");
            check(run.applyAsInt(blockCommand+" add \"valuecmdqa:b\" -1")==1&&block.get(k.id())==10,"block add");
            var blockReloaded=new BlueprintBlockEntity(pos,block.getBlockState());blockReloaded.setLevel(level);
            blockReloaded.loadWithComponents(block.saveWithFullMetadata(level.registryAccess()),level.registryAccess());
            check(blockReloaded.get(k.id())==10,"block native save restores value");
            check(run.applyAsInt(blockCommand+" remove \"valuecmdqa:b\"")==1&&!block.has(k.id()),"block removal");
            level.setBlock(pos,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
            check(run.applyAsInt(blockCommand+" set \"valuecmdqa:b\" 11")==0,"ordinary block rejected");
            check(run.applyAsInt("world remove \"valuecmdqa:w\"")==1&&!bridge.ofLevel(level).has(w.id())&&registry.contains(w.id()),"world removal preserves definition");
            check(run.applyAsInt("world add \"valuecmdqa:w\" 1")==0,"world add never invents missing binding");
            check(run.applyAsInt("player @s remove \"valuecmdqa:p\"")==1&&!ph.has(p.id())&&ph.modifiers().isEmpty(),"player removal also clears associated temporary status");
            RealityMod.LOGGER.info("VALUE_COMMANDS_PASS real dispatcher: five domains, set/add/remove/get, legacy queries, names/Tab, permissions, player isolation, disk/native persistence, read-only NBT, modifiers and rejected input");
            h.succeed();
        }finally{leave.run();a.discard();b.discard();pig.discard();level.removeBlock(pos,false);}
    }
    private ValueCommandsGameTests(){}
}
