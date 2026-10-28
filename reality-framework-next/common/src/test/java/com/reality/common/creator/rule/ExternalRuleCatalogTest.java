package com.reality.common.creator.rule;

import com.reality.common.creator.authoring.ExternalPlayerRuleCompiler;
import com.reality.common.creator.authoring.ExternalPlayerInventoryCompiler;
import com.reality.common.creator.authoring.ExternalPlayerInventoryCompilerTest;
import com.reality.common.creator.authoring.ExternalPlayerViewCompilerTest;
import com.reality.common.creator.schema.CreatorJson;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ExternalRuleCatalogTest {
    private static ExternalPlayerRuleCompiler.Result mixed(String id,String name) {
        var doc=ExternalPlayerRuleCompilerTest.mixed();
        var board=ExternalPlayerViewCompilerTest.board(doc);
        board.addProperty("id",id);board.addProperty("name",name);
        return ExternalPlayerRuleCompiler.compile(doc,id);
    }

    @Test void mixedRuleAndViewProduceOneRowAndSelectionRetainsBoth() {
        var mixed=mixed("catalog-a","混合规则");
        var catalog=new ExternalRuleStore.Catalog(ExternalRuleStore.FORMAT,1,List.of(mixed.rule()),List.of(mixed.view()));
        var unchanged=CreatorJson.JSON.toJson(catalog);
        var rows=ExternalRuleCatalog.rows(catalog);
        assertEquals(1,rows.size());assertEquals("混合规则",rows.get(0).getAsJsonObject().get("name").getAsString());
        var selected=ExternalRuleCatalog.select(catalog,"external:"+mixed.rule().id());
        assertEquals(List.of(mixed.rule()),selected.rules());assertEquals(List.of(mixed.view()),selected.views());
        assertEquals(selected,ExternalRuleCatalog.select(catalog,"混合规则"));
        assertThrows(UnsupportedOperationException.class,()->selected.rules().clear());
        assertEquals(unchanged,CreatorJson.JSON.toJson(catalog));
    }

    @Test void ambiguousNamesRejectButExplicitIdentityStillWorks() {
        var a=mixed("catalog-a","同名");
        var b=mixed("catalog-b","同名");
        var catalog=new ExternalRuleStore.Catalog(ExternalRuleStore.FORMAT,1,List.of(a.rule(),b.rule()),List.of(a.view(),b.view()));
        assertEquals(2,ExternalRuleCatalog.rows(catalog).size());
        assertEquals("规则不存在或重名，请使用 ID",assertThrows(IllegalArgumentException.class,()->ExternalRuleCatalog.select(catalog,"同名")).getMessage());
        assertEquals(List.of(b.rule()),ExternalRuleCatalog.select(catalog,"external:"+b.rule().id()).rules());
        assertThrows(IllegalArgumentException.class,()->ExternalRuleCatalog.select(catalog,"absent"));
    }

    @Test void inventoryRemainsItsOwnRowAndUsesTheSameIdentityLookup() {
        var inventory=ExternalPlayerInventoryCompiler.compile(ExternalPlayerInventoryCompilerTest.document(),"inventory-qa").inventory();
        var catalog=new ExternalRuleStore.Catalog(ExternalRuleStore.FORMAT,1,List.of(),List.of(),List.of(),List.of(inventory));
        assertEquals(1,ExternalRuleCatalog.rows(catalog).size());
        assertEquals(List.of(inventory),ExternalRuleCatalog.select(catalog,inventory.name()).inventories());
        assertTrue(ExternalRuleCatalog.owns(catalog,inventory.name()));
    }

    @Test void closedCatalogAndUnknownExternalIdentityKeepRoutingSemantics() {
        var empty=new ExternalRuleStore.Catalog(ExternalRuleStore.FORMAT,0,List.of());
        assertTrue(ExternalRuleCatalog.rows(null).isEmpty());assertFalse(ExternalRuleCatalog.owns(null,"external:deleted"));
        assertTrue(ExternalRuleCatalog.owns(empty,"external:deleted"));assertFalse(ExternalRuleCatalog.owns(empty,"deleted"));
        assertThrows(IllegalArgumentException.class,()->ExternalRuleCatalog.select(empty,"external:deleted"));
    }
}
