package com.reality.neoforge.client.ui.player;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Checks the actual compiled render path without initializing Minecraft or an OpenGL context. */
class PlayerScreenRenderOrderTest {
    private static final String SCREEN = "net/minecraft/client/gui/screens/Screen";
    private static final String PANEL = "com/reality/neoforge/client/ui/player/RealityPlayerScreen";

    @Test void vanillaScreenOwnsExactlyOneBackgroundBeforeWidgets() throws IOException {
        var calls = calls(method(read(SCREEN), "render"));
        var backgrounds = calls.stream().filter(call -> call.name.equals("renderBackground")).toList();
        assertEquals(1, backgrounds.size());
        var widget = calls.stream().filter(call -> call.owner.equals("net/minecraft/client/gui/components/Renderable")
                && call.name.equals("render")).findFirst().orElseThrow();
        assertTrue(calls.indexOf(backgrounds.getFirst()) < calls.indexOf(widget));
    }

    @Test void playerPanelDoesNotRunAnotherBackgroundPassAfterItsContent() throws IOException {
        assertTrue(read(PANEL).methods.stream().noneMatch(method -> method.name.equals("render")),
                "Inherit Screen.render so its background and widget passes are not duplicated");
    }

    @Test void playerPanelPaintsOnlyAfterTheSuperclassBackdrop() throws IOException {
        var calls = calls(method(read(PANEL), "renderBackground"));
        var backgrounds = calls.stream().filter(call -> call.name.equals("renderBackground")).toList();
        assertEquals(1, backgrounds.size());
        var background = backgrounds.getFirst();
        assertEquals(SCREEN, background.owner);
        assertEquals(Opcodes.INVOKESPECIAL, background.getOpcode());
        int backgroundIndex = calls.indexOf(background);
        var paints = calls.stream().filter(call -> call.owner.equals("net/minecraft/client/gui/GuiGraphics")).toList();
        assertFalse(paints.isEmpty());
        assertTrue(paints.stream().allMatch(call -> calls.indexOf(call) > backgroundIndex),
                "No panel fill or text may precede the full-screen blur/menu background");
        assertTrue(calls.stream().noneMatch(call -> call.name.equals("render")),
                "Do not re-enter Screen.render from its background hook");
    }

    private static ClassNode read(String name) throws IOException {
        try (var input = PlayerScreenRenderOrderTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
            assertNotNull(input, name);
            var node = new ClassNode();
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        }
    }

    private static MethodNode method(ClassNode type, String name) {
        return type.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        var calls = new ArrayList<MethodInsnNode>();
        for (var instruction : method.instructions) if (instruction instanceof MethodInsnNode call) calls.add(call);
        return calls;
    }
}
