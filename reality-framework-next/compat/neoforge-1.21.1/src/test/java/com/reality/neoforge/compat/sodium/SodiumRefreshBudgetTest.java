package com.reality.neoforge.compat.sodium;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SodiumRefreshBudgetTest {
    @Test void idleKeepsUserBudget(){assertEquals(16,SodiumRefreshBudget.limit(16,10,0,0));assertEquals(64,SodiumRefreshBudget.limit(64,10,0,0));}
    @Test void unknownKeepsConfiguredFallback(){assertEquals(16,SodiumRefreshBudget.limit(16,0,100,100));assertEquals(16,SodiumRefreshBudget.limit(16,10,-1,0));}
    @Test void pressureReducesOnlyOwnSupply(){assertEquals(10,SodiumRefreshBudget.limit(16,10,20,0));assertEquals(2,SodiumRefreshBudget.limit(16,10,40,0));assertEquals(2,SodiumRefreshBudget.limit(16,10,0,40));}
    @Test void neverExceedsUserLimitOrStarves(){for(int n=1;n<=64;n++)for(int w=1;w<=64;w++)for(int q:new int[]{0,8,16,64,128,1024}){int v=SodiumRefreshBudget.limit(n,w,q,q);assertTrue(v>0&&v<=n);}}
    @Test void recoversImmediatelyAfterDrain(){assertEquals(2,SodiumRefreshBudget.limit(16,4,100,100));assertEquals(16,SodiumRefreshBudget.limit(16,4,0,0));assertEquals(0,SodiumRefreshBudget.limit(0,4,100,100));}
}
