package com.reality.neoforge.creator.building;

import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import static org.junit.jupiter.api.Assertions.assertEquals;

class BuildingNearFirstWindowTest {
    @Test void repeatedEyeUsesCurrentMembershipAndRank() {
        var window = new BuildingNearFirstWindow.Window();
        for (int round=0; round<120; round++) {
            int salt=round%7;
            double x=Math.floorDiv(round,8)*-3.5;
            double z=Math.floorDiv(round,16)*7.75;
            Predicate<SectionPos> ready = p -> Math.floorMod(p.asLong()^salt,5)!=0;
            ToIntFunction<SectionPos> priority = p -> Math.floorMod(p.x()+p.z()*p.y()+salt,4)-2;
            int limit=round%37;
            assertEquals(BuildingNearFirstWindow.select(x,7.5,z,ready,priority,limit),
                    window.select(x,7.5,z,ready,priority,limit));
        }
    }
}
