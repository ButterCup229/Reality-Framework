package com.reality.neoforge.entity;

import com.mojang.authlib.GameProfile;
import com.reality.core.holder.HolderType;
import com.reality.core.id.VariableId;
import com.reality.core.rule.model.VariableReference;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.EntityType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Real native data reads, but deliberately no entity join or player login/materialisation. */
@GameTestHolder("reality") @PrefixGameTestTemplate(false)
public final class PeekReadGameTests {
    @GameTest(template="empty",batch="peek_read_isolation",timeoutTicks=30)
    public static void preview_never_registers_holders_or_creates_player_state(GameTestHelper h){
        var mod=RealityMod.getInstance();var holders=mod.getHolderBridge().getHolderService();
        var player=new FakePlayer(h.getLevel(),new GameProfile(UUID.randomUUID(),"PeekReadQA"));
        var entity=EntityType.COW.create(h.getLevel());
        if(entity==null)throw new GameTestAssertException("test cow exists");
        var id=VariableId.parse("qa:peek_self");var values=new net.minecraft.nbt.CompoundTag();values.putDouble(id.toString(),17);
        entity.getPersistentData().put("reality:variables",values);
        var before=entity.getPersistentData().copy();var context=new PeekReadContext(entity,player);
        check(context.getVariableValue(VariableReference.target(id)).orElseThrow()==17,"actual target data is visible without a holder");
        check(context.getVariableValue(VariableReference.player("qa:not_bound")).isEmpty(),"missing player value stays missing");
        EntityRealityService.previewAppearance(entity,player,Map.of(VariableReference.target(id),20d));
        check(holders.getHolder(HolderType.ENTITY,entity.getStringUUID())==null,"preview cannot register entity holder or run auto bindings");
        check(holders.getHolder(HolderType.PLAYER,player.getStringUUID())==null,"preview cannot register player holder");
        check(mod.getPlayerStateManager().getPlayerStateService().get(player.getUUID()).isEmpty(),"preview cannot create player state");
        check(before.equals(entity.getPersistentData()),"preview leaves native data unchanged");
        check(entity.getHealth()==entity.getMaxHealth(),"preview leaves health unchanged");
        RealityMod.LOGGER.info("PEEK_READ_ISOLATION_PASS native values, no holder registration, no auto binding, no state creation");
        h.succeed();
    }
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
}
