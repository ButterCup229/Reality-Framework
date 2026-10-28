package com.reality.neoforge.client.refresh;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import java.io.IOException;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

/** Tests actual pinned renderer bytecode, not a hand-written replacement renderer. */
class RenderMixinContractTest {
    private ClassNode read(String name) throws IOException {
        try (var stream = getClass().getClassLoader().getResourceAsStream(name + ".class")) {
            assertNotNull(stream, name);
            var node = new ClassNode();
            new ClassReader(stream).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        }
    }

    @Test void uploadProbeCoversVertexExplicitIndexAndIndexOnlyCalls() throws Exception {
        var node = read("com/mojang/blaze3d/vertex/VertexBuffer");
        var sites = new ArrayList<String>();
        for (var method : node.methods) for (var instruction : method.instructions)
            if (instruction instanceof MethodInsnNode call
                    && call.owner.equals("com/mojang/blaze3d/systems/RenderSystem")
                    && call.name.equals("glBufferData")) {
                assertEquals("(ILjava/nio/ByteBuffer;I)V", call.desc);
                assertTrue(method.name.equals("uploadVertexBuffer") || method.name.equals("uploadIndexBuffer"));
                sites.add(method.name + method.desc);
            }
        assertEquals(3, sites.size());
        assertEquals(3, sites.stream().distinct().count(), "each path is independently measured");
    }

    @Test void compilationProbeTargetsOnlyNeoForgeImplementation() throws Exception {
        var node = read("net/minecraft/client/renderer/chunk/SectionCompiler");
        var implementations = node.methods.stream().filter(m -> m.name.equals("compile") && m.desc.equals(
                "(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderChunkRegion;"
                + "Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;"
                + "Ljava/util/List;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;")).toList();
        assertEquals(1, implementations.size());
    }

    @Test void relinkInvalidatesSamplerTableBeforeProgramLinkEvenWhenIdIsReused() throws Exception {
        var node = read("com/mojang/blaze3d/shaders/ProgramManager");
        var method = node.methods.stream().filter(m -> m.name.equals("linkShader")).findFirst().orElseThrow();
        int at = 0, attach = -1, link = -1;
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call) {
                if (call.name.equals("attachToProgram")) attach = at;
                if (call.name.equals("glLinkProgram")) link = at;
            }
            at++;
        }
        assertTrue(attach >= 0 && link > attach, "same-program relink must invalidate before linking");
    }
}
