package com.reality.neoforge.holder;

import com.reality.core.holder.TemporaryModifier;
import com.reality.core.id.VariableId;
import net.minecraft.nbt.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import java.util.*;

/** Native item components carry statuses with the physical item; never a UUID-only shadow copy. */
public final class TemporaryModifierData {
    private static final String KEY="reality:temporary_modifiers";
    private static final Map<CustomData,List<TemporaryModifier>> CACHE=Collections.synchronizedMap(new WeakHashMap<>());
    private TemporaryModifierData() {}
    public static List<TemporaryModifier> read(CompoundTag root) {
        if(!root.contains(KEY))return List.of();
        var data=root.getCompound(KEY);
        if(data.getInt("format")!=1||!data.contains("entries",Tag.TAG_LIST))throw new IllegalArgumentException("Unsupported temporary modifier data");
        var entries=new ArrayList<TemporaryModifier>();
        for(var tag:data.getList("entries",Tag.TAG_COMPOUND)) {
            var e=(CompoundTag)tag;
            if(!e.contains("id",Tag.TAG_STRING)||!e.contains("variable",Tag.TAG_STRING)||!e.contains("amount",Tag.TAG_ANY_NUMERIC)||!e.contains("expiresAt",Tag.TAG_LONG))throw new IllegalArgumentException("Malformed temporary modifier");
            com.reality.core.holder.RuleEffectSource source=null;
            if(e.contains("source")){var s=e.getCompound("source");if(!s.hasUUID("rule")||!s.contains("generation",Tag.TAG_LONG))throw new IllegalArgumentException("Malformed status source");source=new com.reality.core.holder.RuleEffectSource(s.getUUID("rule"),s.getLong("generation"));}
            entries.add(new TemporaryModifier(e.getString("id"),e.getString("variable"),e.getDouble("amount"),e.getLong("expiresAt"),source,StatusPresentationData.read(e)));
        }
        return TemporaryModifier.validate(entries);
    }
    public static List<TemporaryModifier> read(ItemStack stack) {
        var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY);
        if(!data.getUnsafe().contains(KEY))return List.of();
        return CACHE.computeIfAbsent(data,d->read(d.getUnsafe()));
    }
    public static List<TemporaryModifier> active(List<TemporaryModifier> entries){
        var server=net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();if(server==null||!server.isSameThread()||entries.isEmpty())return entries;
        for(var entry:entries)if(!com.reality.neoforge.creator.rule.ExternalRuleService.statusSourceActive(entry.source()))return entries.stream().filter(m->com.reality.neoforge.creator.rule.ExternalRuleService.statusSourceActive(m.source())).toList();return entries;
    }
    public static void retain(ItemStack stack){var before=read(stack);var after=active(before);if(before!=after)CustomData.update(DataComponents.CUSTOM_DATA,stack,data->write(data,after));}
    public static double value(ItemStack stack,VariableId id,double base,long now){return TemporaryModifier.value(active(read(stack)),id,base,now);}
    public static void write(CompoundTag root,List<TemporaryModifier> entries) {
        if(entries.isEmpty()){root.remove(KEY);return;}
        var data=new CompoundTag();data.putInt("format",1);var values=new ListTag();
        for(var entry:TemporaryModifier.validate(entries)) {
            var e=new CompoundTag();e.putString("id",entry.id());e.putString("variable",entry.variable());e.putDouble("amount",entry.amount());e.putLong("expiresAt",entry.expiresAt());values.add(e);
            if(entry.source()!=null){var s=new CompoundTag();s.putUUID("rule",entry.source().rule());s.putLong("generation",entry.source().generation());e.put("source",s);}
            StatusPresentationData.write(e,entry.presentation());
        }
        data.put("entries",values);root.put(KEY,data);
    }
}
