package com.reality.neoforge.compat.ysm;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipFile;
import static org.junit.jupiter.api.Assertions.*;

class YsmModelCatalogTest {
    @Test void registryReadSignaturesExistInBothOfficialBinariesWithoutInitializingNativeCode()throws Exception{
        for(var entry:Map.of("2.4.1","yesstevemodel-neoforge-1.21-2.4.1-release.jar","2.6.5-neoforge+mc1.21.1","ysm-2.6.5-neoforge+mc1.21.1-release.jar").entrySet()){
            var signature=YsmModelCatalog.signature(entry.getKey());
            try(var jar=new ZipFile(Path.of("../../.compat-reference",entry.getValue()).toFile())){
                var item=jar.getEntry("com/elfmcys/yesstevemodel/"+signature[0]+".class");assertNotNull(item);var methods=new HashSet<String>();
                new ClassReader(jar.getInputStream(item)).accept(new ClassVisitor(Opcodes.ASM9){@Override public MethodVisitor visitMethod(int access,String name,String descriptor,String generic,String[] errors){if((access&(Opcodes.ACC_PUBLIC|Opcodes.ACC_STATIC))==(Opcodes.ACC_PUBLIC|Opcodes.ACC_STATIC))methods.add(name+descriptor);return null;}},ClassReader.SKIP_CODE);
                assertTrue(methods.contains(signature[1]+"()Ljava/util/Map;"));
            }
        }
    }
    @Test void onlyIdsAreCopiedSortedAndValidated(){
        var ids=YsmModelCatalog.ids(Map.of("b",new Object(),"a",new Object()));assertEquals(List.of("a","b"),ids);assertThrows(UnsupportedOperationException.class,()->ids.add("c"));assertEquals(List.of(),YsmModelCatalog.ids(null));
        assertThrows(IllegalArgumentException.class,()->YsmModelCatalog.ids(Map.of("bad\n",new Object())));assertThrows(IllegalArgumentException.class,()->YsmModelCatalog.signature("unverified"));
    }
}
