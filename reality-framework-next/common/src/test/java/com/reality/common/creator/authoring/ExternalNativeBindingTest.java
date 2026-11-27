package com.reality.common.creator.authoring;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalNativeBindingTest {
    @Test void nativeReferencesNeverCompileIntoReplacementTemplateItems() {
        var document=ExternalContentCompilerTest.document();
        var binding=new JsonObject();binding.addProperty("id","90d086e2-f70b-436e-946a-b431b27be645");
        ExternalContentCompilerTest.board(document).add("nativeBinding",binding);
        var unchanged=document.deepCopy();
        var error=assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(document,"board"));
        assertTrue(error.getMessage().contains("原生实物绑定"));assertEquals(unchanged,document);
        var selected=ExternalBoardComponents.select(document,"board","root");
        assertTrue(assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(selected.state(),selected.boardId())).getMessage().contains("原生实物绑定"));
    }
}
