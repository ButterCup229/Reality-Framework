package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Nearby players have the target role. The item's source position stays with its container/carrier. */
final class ItemAreaContext implements StudioDataInput.Context {
    private final BlueprintContext item,player;
    private final CanvasRegion.Position position;
    ItemAreaContext(ItemStack stack,ServerLevel level,ServerPlayer target,CanvasRegion.Position position,List<StudioDataInput> references){
        item=new BlueprintContext(stack,level,null,references);
        var plain=references.stream().map(r->new StudioDataInput(r.kind(),r.source(),r.key(),r.constant(),r.inputs())).toList();
        player=new BlueprintContext(ItemStack.EMPTY,level,target,plain);
        this.position=position;
    }
    public CanvasRegion.Position position(String role){return switch(role){case "self"->position;case "target"->player.position("actor");default->null;};}
    public boolean available(VariableDomain domain){return domain==VariableDomain.ITEM||domain==VariableDomain.WORLD;}
    public OptionalDouble variable(VariableDomain domain,VariableId id){return available(domain)?item.variable(domain,id):OptionalDouble.empty();}
    public OptionalDouble builtin(VariableDomain domain,String key){return available(domain)?item.builtin(domain,key):OptionalDouble.empty();}
    public boolean available(StudioDataInput.Subject subject){return subject.role()==StudioDataInput.Role.TARGET?subject.domain()==VariableDomain.PLAYER:subject.role()==StudioDataInput.Role.DEFAULT&&available(subject.domain());}
    public OptionalDouble variable(StudioDataInput.Subject subject,VariableId id){return !available(subject)?OptionalDouble.empty():subject.role()==StudioDataInput.Role.TARGET?player.variable(subject.domain(),id):variable(subject.domain(),id);}
    public OptionalDouble builtin(StudioDataInput.Subject subject,String key){return !available(subject)?OptionalDouble.empty():subject.role()==StudioDataInput.Role.TARGET?player.builtin(subject.domain(),key):builtin(subject.domain(),key);}
}
