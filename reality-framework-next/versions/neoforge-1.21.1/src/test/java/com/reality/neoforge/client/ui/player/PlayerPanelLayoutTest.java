package com.reality.neoforge.client.ui.player;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlayerPanelLayoutTest {
    @Test void minimumGuiHeightKeepsCreatorPagingAndEditorButtonsDisjoint(){
        var layout=PlayerPanelLayout.forHeight(240,true);
        assertEquals(1,layout.rows());assertEquals(104,layout.listY());
        assertTrue(layout.pagerY()+18<=layout.creatorStatusY(),"paging cannot cover creator connection text");
        assertTrue(layout.pagerY()+18<=layout.creatorActionsY(),"paging cannot cover editor buttons");
        assertTrue(layout.creatorActionsY()+20<=layout.footer());
    }
    @Test void allSupportedGuiHeightsKeepChromeRowsPagingAndFooterSeparated(){
        for(boolean creator:new boolean[]{false,true})for(int height=240;height<=2160;height++){
            var layout=PlayerPanelLayout.forHeight(height,creator);
            assertTrue(layout.rows()>=1,"one visible row");
            assertTrue(layout.top()+19<=layout.searchY(),"title before search");
            assertTrue(layout.searchY()+18<=layout.tabsY(),"search before tabs");
            assertTrue(layout.tabsY()+20<=layout.mediaY(),"tabs before slider");
            assertTrue(layout.mediaY()+20<=layout.listY(),"slider before first list row");
            assertTrue(layout.listY()+layout.rows()*PlayerPanelLayout.ROW_HEIGHT<=layout.pagerY(),"list before paging");
            assertTrue(layout.pagerY()+18<=(creator?layout.creatorStatusY():layout.footer()),"paging before footer controls at "+height);
            if(creator)assertTrue(layout.creatorStatusY()+9<=layout.creatorActionsY(),"connection text before editor buttons");
        }
    }
    @Test void normalHeightKeepsExistingSpacingAndNonCreatorLayout(){
        var normal=PlayerPanelLayout.forHeight(360,true);assertEquals(12,normal.top());assertEquals(47,normal.searchY());assertEquals(76,normal.tabsY());assertEquals(100,normal.mediaY());assertEquals(126,normal.listY());
        var player=PlayerPanelLayout.forHeight(240,false);assertEquals(126,player.listY());assertEquals(76,player.tabsY());
    }
}
