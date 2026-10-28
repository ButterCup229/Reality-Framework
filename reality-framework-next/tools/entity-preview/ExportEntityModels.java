import com.google.gson.Gson;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.*;
import java.nio.file.*;
import java.util.*;

/** Exports Minecraft's real baked geometry and UVs without a game window or GL context. */
public final class ExportEntityModels {
    static final Map<String,LayerDefinition> definitions=new HashMap<>();
    record Mesh(List<Float> positions, List<Float> uv) {}
    static final class Sink implements VertexConsumer {
        final List<Float> positions = new ArrayList<>(), uv = new ArrayList<>();
        public VertexConsumer addVertex(float x,float y,float z) { positions.add(round(x));positions.add(round(-y));positions.add(round(-z));return this; }
        public VertexConsumer setUv(float u,float v) {uv.add(round(u));uv.add(round(1-v));return this;}
        public VertexConsumer setColor(int r,int g,int b,int a){return this;}
        public VertexConsumer setUv1(int u,int v){return this;}
        public VertexConsumer setUv2(int u,int v){return this;}
        public VertexConsumer setNormal(float x,float y,float z){return this;}
        static float round(float value){return Math.round(value*100000f)/100000f;}
    }
    public static void main(String[] args) throws Exception {
        var output = new TreeMap<String,Mesh>();
        // Use vanilla model factories: no hand-drawn approximations of entity anatomy or UVs.
        for (String name : List.of("Allay","Armadillo","Axolotl","Bat","Bee","Blaze","Camel","Chicken","Cod","Cow","Dolphin","Enderman","Endermite","Fox","Frog","Ghast","Goat","Guardian","Hoglin","IronGolem","LavaSlime","Panda","Phantom","PolarBear","Rabbit","Ravager","Salmon","Sheep","SheepFur","Shulker","Silverfish","SnowGolem","Spider","Squid","Strider","Turtle","Vex","Warden","Witch")) {
            try {
                var type=Class.forName("net.minecraft.client.model."+name+"Model");
                var method=Arrays.stream(type.getDeclaredMethods()).filter(m->java.lang.reflect.Modifier.isStatic(m.getModifiers())&&m.getParameterCount()==0&&m.getReturnType()==LayerDefinition.class).findFirst().orElseThrow();
                export(output,name,(LayerDefinition)method.invoke(null));
            } catch (ReflectiveOperationException|NoSuchElementException e) {System.out.println("Unsupported factory: "+name+" "+e.getClass().getSimpleName());}
        }
        for(String name:List.of("Skeleton","Illager","Parrot","Sniffer","Tadpole","ZombieVillager")) {
            var type=Class.forName("net.minecraft.client.model."+name+"Model");
            var method=Arrays.stream(type.getDeclaredMethods()).filter(m->java.lang.reflect.Modifier.isStatic(m.getModifiers())&&m.getParameterCount()==0&&m.getReturnType()==LayerDefinition.class).findFirst().orElseThrow();
            export(output,name,(LayerDefinition)method.invoke(null));
        }
        export(output,"Creeper",CreeperModel.createBodyLayer(CubeDeformation.NONE));
        export(output,"Pig",PigModel.createBodyLayer(CubeDeformation.NONE));
        export(output,"Ocelot",LayerDefinition.create(OcelotModel.createBodyMesh(CubeDeformation.NONE),64,32));
        export(output,"Wolf",LayerDefinition.create(WolfModel.createMeshDefinition(CubeDeformation.NONE),64,32));
        export(output,"Villager",LayerDefinition.create(VillagerModel.createBodyModel(),64,64));
        export(output,"Horse",LayerDefinition.create(HorseModel.createBodyMesh(CubeDeformation.NONE),64,64));
        export(output,"Piglin",LayerDefinition.create(PiglinModel.createMesh(CubeDeformation.NONE),64,64));
        export(output,"Llama",LlamaModel.createBodyLayer(CubeDeformation.NONE));
        export(output,"WitherBoss",WitherBossModel.createBodyLayer(CubeDeformation.NONE));
        export(output,"Slime",SlimeModel.createInnerBodyLayer());
        export(output,"SlimeOuter",SlimeModel.createOuterBodyLayer());
        export(output,"Drowned",DrownedModel.createBodyLayer(CubeDeformation.NONE));
        export(output,"DrownedOuter",DrownedModel.createBodyLayer(new CubeDeformation(.25f)));
        export(output,"Humanoid",LayerDefinition.create(HumanoidModel.createMesh(CubeDeformation.NONE,0),64,64));
        for(String name:List.of("Cow","Pig","Sheep","SheepFur","Chicken","Wolf","Ocelot","Fox","Panda","PolarBear","Rabbit","Goat","Turtle","Humanoid","Piglin","ZombieVillager","Drowned","DrownedOuter")) {
            ModelPart root=definitions.get(name).bakeRoot();
            String cls=name.equals("DrownedOuter")?"Drowned":name;
            var model=(EntityModel<?>)Class.forName("net.minecraft.client.model."+cls+"Model").getConstructor(ModelPart.class).newInstance(root);
            model.young=true;Sink sink=new Sink();model.renderToBuffer(new PoseStack(),sink,0,0,-1);
            output.put(name+"Baby",new Mesh(sink.positions,sink.uv));
        }
        // Hierarchical baby models use uniform scaling in their vanilla renderer.
        for(String name:List.of("Villager","Armadillo","Axolotl","Bee","Camel","Dolphin","Hoglin","Strider","Sniffer")) {
            Sink sink=new Sink();PoseStack pose=new PoseStack();pose.translate(0,.75,0);pose.scale(.5f,.5f,.5f);
            definitions.get(name).bakeRoot().visit(pose,(p,path,index,cube)->cube.compile(p,sink,0,0,-1));
            output.put(name+"Baby",new Mesh(sink.positions,sink.uv));
        }
        for(String family:List.of("Humanoid","Piglin","ZombieVillager")) for(String slot:List.of("head","chest","legs","feet")) for(boolean baby:List.of(false,true)) {
            CubeDeformation deformation=new CubeDeformation(slot.equals("legs")?.5f:1f);
            LayerDefinition definition=family.equals("ZombieVillager")?ZombieVillagerModel.createArmorLayer(deformation):LayerDefinition.create(family.equals("Piglin")?PiglinModel.createMesh(deformation):HumanoidModel.createMesh(deformation,0),64,32);
            var armor=new HumanoidModel<>(definition.bakeRoot());armor.setAllVisible(false);armor.young=baby;
            switch(slot){case "head"-> {armor.head.visible=true;armor.hat.visible=true;}case "chest"->{armor.body.visible=true;armor.leftArm.visible=true;armor.rightArm.visible=true;}case "legs"->{armor.body.visible=true;armor.leftLeg.visible=true;armor.rightLeg.visible=true;}case "feet"->{armor.leftLeg.visible=true;armor.rightLeg.visible=true;}}
            Sink sink=new Sink();armor.renderToBuffer(new PoseStack(),sink,0,0,-1);output.put(family+"Armor_"+slot+(baby?"Baby":""),new Mesh(sink.positions,sink.uv));
        }
        Files.writeString(Path.of(args[0]),new Gson().toJson(output));
        System.out.println("Exported "+output.size()+" vanilla baked entity layers");
    }
    static void export(Map<String,Mesh> output,String name,LayerDefinition layer) {
        definitions.put(name,layer);
        ModelPart root=layer.bakeRoot();Sink sink=new Sink();
        root.visit(new PoseStack(),(pose,path,index,cube)->cube.compile(pose,sink,0,0,-1));
        if(sink.positions.isEmpty()||sink.positions.size()/3!=sink.uv.size()/2||sink.positions.size()%12!=0)throw new IllegalStateException("Invalid mesh "+name);
        output.put(name,new Mesh(sink.positions,sink.uv));
    }
}
