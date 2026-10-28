package com.reality.common.creator.assets;


import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Public geometry only. No authoring graph, file names, script, URL or gameplay state. */
public record PublishedMesh(List<Material> materials, List<Part> parts,Motion motion) {
    public static final int VERSION=2, MAX_TRIANGLES=8192, MAX_MATERIALS=16,MAX_ANIMATED_VERTICES=98_304;
    public PublishedMesh(List<Material> materials,List<Part> parts){this(materials,parts,null);}
    /** Uniformly sampled loop. Only positions/normals change; UVs, materials and topology are shared. */
    public record Motion(double duration,List<String> frames){
        public Motion{frames=List.copyOf(frames);if(!Double.isFinite(duration)||duration<=0||duration>60||frames.size()<2||frames.size()>120)throw invalid("动画时长或帧数超限");}
    }
    public record Material(String png, int width, int height, String alpha, boolean doubleSided) {
        public Material {
            Objects.requireNonNull(png);
            if(png.length()>5_333_336||width<1||height<1||width>4096||height>4096
                    ||!Set.of("OPAQUE","MASK","BLEND").contains(alpha))throw invalid("材质无效");
        }
        public byte[] bytes(){return Base64.getDecoder().decode(png);}
    }
    /** XYZ, normal XYZ, UV, linear RGBA; three vertices per triangle. */
    public record Part(String id,int material,List<Double> vertices) {
        public Part {
            vertices=List.copyOf(vertices);
            if(id==null||!id.matches("node:[0-9]{1,3}/primitive:[0-9]{1,3}")||material<0
                    ||vertices.isEmpty()||vertices.size()%36!=0||vertices.size()>MAX_TRIANGLES*36
                    ||vertices.stream().anyMatch(v->v==null||!Double.isFinite(v)||Math.abs(v)>1_000_000))throw invalid("网格数据无效");
        }
    }
    public PublishedMesh {
        materials=List.copyOf(materials);parts=List.copyOf(parts);
        int materialCount=materials.size();
        if(materials.isEmpty()||materials.size()>MAX_MATERIALS||parts.isEmpty()||parts.size()>256
                ||parts.stream().mapToInt(p->p.vertices().size()/36).sum()>MAX_TRIANGLES
                ||parts.stream().anyMatch(p->p.material()>=materialCount)
                ||parts.stream().map(Part::id).distinct().count()!=parts.size())throw invalid("模型容量或材质引用无效");
        if(motion!=null){
            int vertices=parts.stream().mapToInt(p->p.vertices().size()/12).sum();
            if((long)vertices*motion.frames().size()>MAX_ANIMATED_VERTICES)throw invalid("动画几何超过预算，请降低采样率或简化模型");
            for(String frame:motion.frames()){
                if(frame.length()!=(vertices*24+2)/3*4)throw invalid("动画帧长度无效");
                var bytes=java.nio.ByteBuffer.wrap(Base64.getDecoder().decode(frame)).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                if(bytes.remaining()!=vertices*24)throw invalid("动画帧拓扑不一致");
                while(bytes.hasRemaining()){float v=bytes.getFloat();if(!Float.isFinite(v)||Math.abs(v)>1_000_000)throw invalid("动画帧含非法坐标");}
            }
        }
    }
    public PublishedMesh frame(int index){
        if(motion==null)return this;
        var input=java.nio.ByteBuffer.wrap(Base64.getDecoder().decode(motion.frames().get(index))).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        var result=new ArrayList<Part>();for(var part:parts){var values=new ArrayList<>(part.vertices());for(int at=0;at<values.size();at+=12)for(int c=0;c<6;c++)values.set(at+c,(double)input.getFloat());result.add(new Part(part.id(),part.material(),values));}
        return new PublishedMesh(materials,result);
    }
    public byte[] encode(){
        var root=new JsonObject();root.addProperty("realityMesh",VERSION);
        root.add("mesh",new Gson().toJsonTree(this));return root.toString().getBytes(StandardCharsets.UTF_8);
    }
    public record Plane(double x,double y,double z,double nx,double ny,double nz){}
    /** A placed optical window needs one clipping plane. Held panes need no world clipping. */
    public Plane plane(Set<String> selected){
        Plane plane=null;int found=0;
        for(var part:parts)if(selected.contains(part.id())){
            found++;var v=part.vertices();
            for(int at=0;at<v.size()&&plane==null;at+=36){
                double ax=v.get(at+12)-v.get(at),ay=v.get(at+13)-v.get(at+1),az=v.get(at+14)-v.get(at+2);
                double bx=v.get(at+24)-v.get(at),by=v.get(at+25)-v.get(at+1),bz=v.get(at+26)-v.get(at+2);
                double nx=ay*bz-az*by,ny=az*bx-ax*bz,nz=ax*by-ay*bx,length=Math.sqrt(nx*nx+ny*ny+nz*nz);
                if(length>1e-10)plane=new Plane(v.get(at)+.5,v.get(at+1)+.5,v.get(at+2)+.5,nx/length,ny/length,nz/length);
            }
        }
        if(plane==null||found!=selected.size())throw invalid("镜片缺少有效表面");
        for(var part:parts)if(selected.contains(part.id()))for(int at=0;at<part.vertices().size();at+=12){
            var v=part.vertices();double distance=(v.get(at)+.5-plane.x)*plane.nx+(v.get(at+1)+.5-plane.y)*plane.ny+(v.get(at+2)+.5-plane.z)*plane.nz;
            if(Math.abs(distance)>.001)throw invalid("放置模型的镜片部件需共面；请选单面镜片，不能将厚玻璃的侧面或多面外壳同时作为窗口");
        }
        return plane;
    }
    public static PublishedMesh decode(byte[] bytes){
        if(bytes.length>AssetPayloads.MAX_OUTPUT_BYTES)throw invalid("模型容量超限");
        var root=JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();
        int version=root.get("realityMesh").getAsInt();
        if(!root.keySet().equals(Set.of("realityMesh","mesh"))||version<1||version>VERSION)throw invalid("模型版本不支持");
        var mesh=new Gson().fromJson(root.get("mesh"),PublishedMesh.class);
        if(version<2&&mesh.motion()!=null)throw invalid("旧模型格式不能包含动画");
        long pixels=0;
        for(var material:mesh.materials()){
            pixels+=(long)material.width()*material.height();
            if(pixels>AssetPayloads.MAX_PIXELS)throw invalid("模型贴图总像素超限");
            AssetPayloads.validatePublishedEntityPng(material.bytes(),material.width(),material.height());
        }
        return mesh;
    }
    private static IllegalArgumentException invalid(String message){return new IllegalArgumentException("自定义模型："+message);}
}
