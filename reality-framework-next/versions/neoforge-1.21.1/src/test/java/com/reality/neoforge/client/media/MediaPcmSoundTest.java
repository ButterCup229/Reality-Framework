package com.reality.neoforge.client.media;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;

/** Native sound instances need bootstrapped MC registries; actual playback is in MediaClientSmoke. */
class MediaPcmSoundTest {
    private ClassNode type() throws Exception {
        try(var input=getClass().getResourceAsStream("/com/reality/neoforge/client/media/MediaPcmSound.class")){
            var result=new ClassNode();new ClassReader(input).accept(result,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);return result;
        }
    }
    @Test void mediaUsesMasterRatherThanARegularSoundCategory() throws Exception {
        var fields=new java.util.ArrayList<String>();
        for(var method:type().methods)for(var instruction:method.instructions)
            if(instruction instanceof FieldInsnNode field&&field.owner.equals("net/minecraft/sounds/SoundSource"))fields.add(field.name);
        assertEquals(java.util.List.of("MASTER"),fields);
    }
    @Test void nativeTicksRefreshLocalGainWithoutAReplayCall() throws Exception {
        var type=type();assertTrue(type.interfaces.contains("net/minecraft/client/resources/sounds/TickableSoundInstance"));
        var volume=type.methods.stream().filter(m->m.name.equals("getVolume")).findFirst().orElseThrow();
        boolean local=false,parent=false;
        for(var instruction:volume.instructions)if(instruction instanceof MethodInsnNode call){
            if(call.owner.endsWith("/ClientMediaSettings")&&call.name.equals("volume"))local=true;
            if(call.owner.endsWith("/AbstractSoundInstance")&&call.name.equals("getVolume"))parent=true;
            assertFalse(call.name.equals("play")||call.name.equals("getStream"));
        }
        assertTrue(local&&parent);
    }
    @Test void startingMutedIsAllowed() throws Exception {
        var method=type().methods.stream().filter(m->m.name.equals("canStartSilent")).findFirst().orElseThrow();
        assertEquals(org.objectweb.asm.Opcodes.ICONST_1,method.instructions.getFirst().getOpcode());
    }
}
