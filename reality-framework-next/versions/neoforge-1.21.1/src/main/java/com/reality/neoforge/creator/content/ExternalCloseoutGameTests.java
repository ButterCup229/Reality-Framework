package com.reality.neoforge.creator.content;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
/** Dedicated namespace: do not replay unrelated container/UI acceptance scenes. */
@GameTestHolder("reality_closeout_qa") @PrefixGameTestTemplate(false)
public final class ExternalCloseoutGameTests {
    @GameTest(template="empty",batch="closeout_bulk",timeoutTicks=200)
    public static void hundred_instances(GameTestHelper h)throws Exception{
        ExternalBlockOverrideGameTests.hundred_instances_update_once_keep_values_and_restore_latest_template(h);
    }
}
