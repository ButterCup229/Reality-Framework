package com.reality.common.creator.media;

import com.reality.common.creator.media.dsp.JsynPlateReverb;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.tools.ToolProvider;
import java.nio.file.*;
import java.net.URLClassLoader;
import java.lang.reflect.Field;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Executes unchanged upstream DSP source with buffer-only ports (no device/synth).
 * This is an algorithm comparison, not a JSyn engine or Minecraft integration test. */
class JsynPlateReferenceTest {
    @TempDir Path temp;
    void write(String name,String source)throws Exception{Path p=temp.resolve(name);Files.createDirectories(p.getParent());Files.writeString(p,source);}
    static Object field(Object instance,String name)throws Exception{Field f=instance.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(instance);}
    @Test void adaptedTankMatchesPinnedOriginalAt44100HzAcrossPackets()throws Exception{
        for(String name:List.of("PlateReverb","SimpleDelay","AllPassDelay","PseudoRandom")){
            String folder=name.equals("PlateReverb")?"unitgen":name.equals("PseudoRandom")?"util":"dsp";
            try(var in=getClass().getResourceAsStream("/audio/jsyn-reference/"+name+".java")){assertNotNull(in);write("com/jsyn/"+folder+"/"+name+".java",new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));}
        }
        write("com/jsyn/unitgen/UnitGenerator.java","package com.jsyn.unitgen; public abstract class UnitGenerator { protected void addPort(Object p){} public abstract void generate(int start,int limit); }");
        write("com/jsyn/ports/UnitInputPort.java","package com.jsyn.ports; public class UnitInputPort { private final double[] v=new double[256]; public UnitInputPort(String n){} public void setup(double lo,double value,double hi){java.util.Arrays.fill(v,value);} public double[] getValues(){return v;} }");
        write("com/jsyn/ports/UnitOutputPort.java","package com.jsyn.ports; public class UnitOutputPort { private final double[][] v; public UnitOutputPort(int n,String name){v=new double[n][256];} public double[] getValues(int i){return v[i];} }");
        var compiler=ToolProvider.getSystemJavaCompiler();assertNotNull(compiler);
        var args=new ArrayList<>(List.of("-encoding","UTF-8","-d",temp.toString()));
        try(var paths=Files.walk(temp)){paths.filter(p->p.toString().endsWith(".java")).forEach(p->args.add(p.toString()));}
        assertEquals(0,compiler.run(null,null,null,args.toArray(String[]::new)));
        try(var loader=new URLClassLoader(new java.net.URL[]{temp.toUri().toURL()},ClassLoader.getPlatformClassLoader())){
            var clazz=loader.loadClass("com.jsyn.unitgen.PlateReverb");Object reference=clazz.getConstructor(double.class).newInstance(1d);
            for(String side:List.of("mLeftSide","mRightSide")){
                Object prng=field(field(field(field(reference,side),"variableDelay"),"mModulator"),"randomNum");
                prng.getClass().getMethod("setSeed",int.class).invoke(prng,99887766);
            }
            Object in=clazz.getField("input").get(reference),out=clazz.getField("output").get(reference);
            double[] input=(double[])in.getClass().getMethod("getValues").invoke(in);
            double[] left=(double[])out.getClass().getMethod("getValues",int.class).invoke(out,0),right=(double[])out.getClass().getMethod("getValues",int.class).invoke(out,1);
            var adapted=new JsynPlateReverb(1,44100,2,.5);var random=new Random(29);
            for(int packet=0;packet<400;packet++){
                for(int i=0;i<input.length;i++)input[i]=packet<40?(random.nextDouble()-.5)*.1:0;
                clazz.getMethod("generate",int.class,int.class).invoke(reference,0,input.length);
                for(int i=0;i<input.length;i++)assertEquals((left[i]+right[i])*.5,adapted.apply(input[i]),1e-7,"packet "+packet+", frame "+i);
            }
        }
    }
}
