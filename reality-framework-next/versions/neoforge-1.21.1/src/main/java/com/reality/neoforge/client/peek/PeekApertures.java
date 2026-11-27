package com.reality.neoforge.client.peek;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import java.util.*;

/** An opaque sprite never requests a scene draw. Real pixel transmission is sampled
 * again in the shader, using the same atlas UVs as the housing. Flat item sprites
 * exclude transparent background connected to the edge of their texture. */
final class PeekApertures {
    private record Mask(boolean transparent,int width,int height,BitSet interior){}
    private static final Map<SpriteContents,Mask> sprites=new WeakHashMap<>();
    private static final Map<BakedQuad,List<BakedQuad>> flat=new WeakHashMap<>();
    private static final Direction[] FACES=Direction.values();

    private static Mask mask(SpriteContents sprite){
        return sprites.computeIfAbsent(sprite,s->{
            var image=s.getOriginalImage();int w=s.width(),h=s.height();
            byte[] alpha=new byte[w*h];boolean transparent=false;
            for(int i=0;i<alpha.length;i++){
                alpha[i]=(byte)(image.getPixelRGBA(i%w,i/w)>>>24);
                if(alpha[i]!=(byte)255)transparent=true;
            }
            var interior=new BitSet(alpha.length);if(!transparent)return new Mask(false,w,h,interior);
            int[] queue=new int[alpha.length];int count=0;var outside=new BitSet(alpha.length);
            for(int i=0;i<alpha.length;i++)if(alpha[i]==0&&(i%w==0||i%w==w-1||i<w||i>=w*(h-1))){outside.set(i);queue[count++]=i;}
            for(int at=0;at<count;at++){
                int i=queue[at],x=i%w;
                for(int d=0;d<4;d++){
                    int n=switch(d){case 0->x>0?i-1:-1;case 1->x+1<w?i+1:-1;case 2->i-w;default->i+w;};
                    if(n>=0&&n<alpha.length&&alpha[n]==0&&!outside.get(n)){outside.set(n);queue[count++]=n;}
                }
            }
            for(int i=0;i<alpha.length;i++)if(alpha[i]!=(byte)255&&!outside.get(i))interior.set(i);
            return new Mask(true,w,h,interior);
        });
    }
    static List<BakedQuad> quads(BakedModel model,BlockState state,ModelData data,boolean flatItem,long seed){
        if(model==null||model.isCustomRenderer())return List.of();
        var output=new ArrayList<BakedQuad>();var random=RandomSource.create(seed);
        for(int face=0;face<=FACES.length;face++){
            random.setSeed(seed);
            for(var q:model.getQuads(state,face==FACES.length?null:FACES[face],random,data,null)){
                var mask=mask(q.getSprite().contents());
                if(!mask.transparent())continue;
                if(!flatItem)output.add(q);
                else if(q.getDirection().getAxis()==Direction.Axis.Z&&!mask.interior().isEmpty())
                    output.addAll(flat.computeIfAbsent(q,key->flatParts(key,mask)));
            }
        }
        return output;
    }
    private static float field(int[] vertices,int stride,int index,int offset){return Float.intBitsToFloat(vertices[index*stride+offset]);}
    private static List<BakedQuad> flatParts(BakedQuad q,Mask m){
        var vertices=q.getVertices();int stride=vertices.length/4;var sprite=q.getSprite();
        float u0=field(vertices,stride,0,4),v0=field(vertices,stride,0,5),du=field(vertices,stride,1,4)-u0,dv=field(vertices,stride,1,5)-v0;
        float eu=field(vertices,stride,3,4)-u0,ev=field(vertices,stride,3,5)-v0,det=du*ev-dv*eu;
        if(Math.abs(det)<1e-12f)return List.of();
        var result=new ArrayList<BakedQuad>();
        for(int y=0;y<m.height;y++)for(int x=0;x<m.width;){
            if(!m.interior.get(y*m.width+x)){x++;continue;}
            int end=x+1;while(end<m.width&&m.interior.get(y*m.width+end))end++;
            int[] clipped=vertices.clone();
            for(int i=0;i<4;i++){
                float u=sprite.getU((float)(i==1||i==2?end:x)/m.width),v=sprite.getV((float)(i>=2?y+1:y)/m.height);
                float a=Math.clamp(((u-u0)*ev-(v-v0)*eu)/det,0f,1f),c=Math.clamp((du*(v-v0)-dv*(u-u0))/det,0f,1f);
                for(int f=0;f<3;f++){
                    float origin=field(vertices,stride,0,f);
                    clipped[i*stride+f]=Float.floatToRawIntBits(origin+a*(field(vertices,stride,1,f)-origin)+c*(field(vertices,stride,3,f)-origin));
                }
                clipped[i*stride+4]=Float.floatToRawIntBits(u0+a*du+c*eu);clipped[i*stride+5]=Float.floatToRawIntBits(v0+a*dv+c*ev);
            }
            result.add(new BakedQuad(clipped,q.getTintIndex(),q.getDirection(),sprite,q.isShade(),q.hasAmbientOcclusion()));x=end;
        }return List.copyOf(result);
    }
    private PeekApertures(){}
}
