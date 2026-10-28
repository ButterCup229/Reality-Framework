package com.reality.common.creator.assets;


import com.google.gson.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded glTF 2.0 triangle importer. Animations are sampled once at publication, not per object tick. */
public final class GltfModelCompiler {
    public static final int MAX_INPUT=1_200_000;
    private final JsonObject doc;
    private final List<byte[]> buffers=new ArrayList<>();
    private final List<PublishedMesh.Material> materials=new ArrayList<>();
    private final List<PublishedMesh.Part> parts=new ArrayList<>();
    private final Map<Integer,Integer> materialIds=new HashMap<>();
    private final Set<Integer> visited=new LinkedHashSet<>(),path=new HashSet<>();
    private final Map<Integer,double[]> worlds=new HashMap<>();
    private record Access(int index,int components,boolean indices){}
    private final Map<Access,double[][]> accessors=new HashMap<>();
    private Map<Integer,JsonObject> animated=Map.of();
    private final AssetPayloads.PreparedAsset override;
    private int triangles,accessed;
    private long pixels;
    private GltfModelCompiler(byte[] source,AssetPayloads.PreparedAsset override){
        this.override=override;
        byte[] binary=null;
        if(source.length<2||source.length>MAX_INPUT)throw error("模型超过 1.2 MB 或为空");
        if(source.length>=12&&ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN).getInt()==0x46546c67){
            var input=ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN);
            input.getInt();if(input.getInt()!=2||input.getInt()!=source.length)throw error("GLB 文件头无效");
            byte[] json=null;int count=0;
            while(input.hasRemaining()){
                if(input.remaining()<8)throw error("GLB 分块不完整");
                int length=input.getInt(),type=input.getInt();
                if(length<0||length%4!=0||length>input.remaining())throw error("GLB 分块长度无效");
                var chunk=new byte[length];input.get(chunk);
                if(type==0x4e4f534a&&count==0&&json==null)json=chunk;
                else if(type==0x004e4942&&count==1&&binary==null)binary=chunk;
                else throw error("GLB 分块次序或类型不支持");count++;
            }
            if(json==null)throw error("GLB 缺少 JSON");doc=parse(json);
        }else doc=parse(source);
        if(!str(obj(doc,"asset"),"version","").equals("2.0"))throw error("只支持 glTF 2.0");
        if(!arr(doc,"extensionsRequired").isEmpty()||!arr(doc,"extensionsUsed").isEmpty())throw error("模型扩展尚未支持，请导出不带压缩或 PBR 扩展的 glTF 2.0");
        limit("animations",32);limit("skins",32);
        limit("nodes",512);limit("meshes",256);limit("materials",16);limit("images",16);limit("accessors",512);limit("bufferViews",512);limit("buffers",16);
        for(var value:arr(doc,"buffers")){
            var buffer=value.getAsJsonObject();byte[] bytes;
            if(buffer.has("uri"))bytes=data(str(buffer,"uri",""),false);
            else if(buffers.isEmpty()&&binary!=null)bytes=binary;
            else throw error("模型缓冲缺少内嵌内容");
            int length=integer(buffer,"byteLength",-1);
            if(length<0||length>bytes.length||bytes.length-length>3)throw error("模型缓冲长度不符");
            buffers.add(Arrays.copyOf(bytes,length));
        }
    }
    public static PublishedMesh compile(JsonObject asset,JsonObject props,String kind,AssetPayloads.PreparedAsset texture){
        if(!str(asset,"kind","").equals("model"))throw error("模型引用不能指向贴图");
        var compiler=new GltfModelCompiler(data(str(asset,"data",""),false),texture);
        compiler.buildScene(Map.of());
        if(compiler.parts.isEmpty())throw error("模型场景中没有三角形");
        double[] min={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY},max={-Double.MAX_VALUE,-Double.MAX_VALUE,-Double.MAX_VALUE};
        for(var part:compiler.parts)for(int at=0;at<part.vertices().size();at+=12)for(int axis=0;axis<3;axis++){
            double n=part.vertices().get(at+axis);min[axis]=Math.min(min[axis],n);max[axis]=Math.max(max[axis],n);
        }
        double extent=Math.max(max[0]-min[0],Math.max(max[1]-min[1],max[2]-min[2]));
        if(!Double.isFinite(extent)||extent<1e-9)throw error("模型尺寸为空或无效");
        double scale=kind.equals("entity")?1:number(props,"visualScale",1);
        if(scale<=0||scale>256)throw error("模型外观缩放必须在 0 到 256 之间");
        var rotation=rotation(number(props,"rotationX",0),number(props,"rotationY",0),number(props,"rotationZ",0));
        var output=normalize(compiler.parts,min,max,extent,scale,rotation);
        var motion=compiler.motion(props,min,max,extent,scale,rotation);
        return new PublishedMesh(compiler.materials,output,motion);
    }
    private static List<PublishedMesh.Part> normalize(List<PublishedMesh.Part> parts,double[] min,double[] max,double extent,double scale,double[] rotation){
        var output=new ArrayList<PublishedMesh.Part>();
        for(var part:parts){var vertices=new ArrayList<>(part.vertices());
            for(int at=0;at<vertices.size();at+=12){
                double[] point=new double[3];for(int axis=0;axis<3;axis++)point[axis]=(vertices.get(at+axis)-(min[axis]+max[axis])/2)/extent*scale;
                point=apply(rotation,point,1);var normal=apply(rotation,new double[]{vertices.get(at+3),vertices.get(at+4),vertices.get(at+5)},0);
                for(int axis=0;axis<3;axis++){vertices.set(at+axis,point[axis]);vertices.set(at+3+axis,normal[axis]);}
            }
            output.add(new PublishedMesh.Part(part.id(),part.material(),vertices));
        }
        return output;
    }
    private void buildScene(Map<Integer,JsonObject> transforms){
        animated=transforms;parts.clear();visited.clear();path.clear();worlds.clear();triangles=0;
        int scene=integer(doc,"scene",0);var scenes=arr(doc,"scenes");if(scene<0||scene>=scenes.size())throw error("模型缺少有效默认场景");
        for(var node:arr(scenes.get(scene).getAsJsonObject(),"nodes"))node(exact(node),identity());
        for(int index:visited){var node=entry("nodes",index);if(node.has("mesh")){
            var primitives=arr(entry("meshes",integer(node,"mesh",-1)),"primitives");if(primitives.size()>256)throw error("部件数量超限");
            for(int i=0;i<primitives.size();i++)primitive(index,i,primitives.get(i).getAsJsonObject(),worlds.get(index));
        }}
    }
    private void node(int index,double[] parent){
        if(!path.add(index))throw error("模型节点存在循环");
        if(!visited.add(index))throw error("场景节点有多个父节点");
        var node=entry("nodes",index);if(node.has("weights"))throw error("形变权重尚未支持");
        double[] matrix=transform(animated.getOrDefault(index,node)),world=multiply(parent,matrix);worlds.put(index,world);
        for(var child:arr(node,"children"))node(exact(child),world);path.remove(index);
    }
    private void primitive(int node,int primitive,JsonObject mesh,double[] matrix){
        if(integer(mesh,"mode",4)!=4||mesh.has("targets")||mesh.has("extensions"))throw error("只支持无形变的 TRIANGLES 网格");
        var attrs=obj(mesh,"attributes");if(!Set.of("POSITION","NORMAL","TEXCOORD_0","COLOR_0","JOINTS_0","WEIGHTS_0").containsAll(attrs.keySet()))throw error("网格含未支持的顶点通道（每顶点最多 4 个骨骼权重）");
        double[][] positions=accessor(integer(attrs,"POSITION",-1),3,false),normals=attrs.has("NORMAL")?accessor(integer(attrs,"NORMAL",-1),3,false):null;
        double[][] uv=attrs.has("TEXCOORD_0")?accessor(integer(attrs,"TEXCOORD_0",-1),2,false):null;
        double[][] colors=attrs.has("COLOR_0")?accessor(integer(attrs,"COLOR_0",-1),0,false):null;
        double[][] transforms=skin(node,attrs,positions.length,matrix);
        if(normals!=null&&normals.length!=positions.length||uv!=null&&uv.length!=positions.length||colors!=null&&colors.length!=positions.length)throw error("顶点通道长度不同");
        int[] indices;
        if(mesh.has("indices")){var raw=accessor(integer(mesh,"indices",-1),1,true);indices=new int[raw.length];for(int i=0;i<raw.length;i++)indices[i]=(int)raw[i][0];}
        else{indices=new int[positions.length];for(int i=0;i<indices.length;i++)indices[i]=i;}
        if(indices.length%3!=0||(triangles+=indices.length/3)>PublishedMesh.MAX_TRIANGLES)throw error("模型最多支持 8192 个三角形");
        int mat=integer(mesh,"material",-1),material=materialIds.computeIfAbsent(mat,this::material);
        var original=mat<0?new JsonObject():entry("materials",mat);var pbr=obj(original,"pbrMetallicRoughness");
        double[] factor=vector(pbr,"baseColorFactor",new double[]{1,1,1,1});
        if(pbr.has("baseColorTexture")&&uv==null)throw error("贴图网格缺少 TEXCOORD_0");
        var output=new ArrayList<Double>(indices.length*12);
        for(int at=0;at<indices.length;at+=3){
            double[][] points=new double[3][];
            for(int c=0;c<3;c++){int i=indices[at+c];if(i<0||i>=positions.length)throw error("三角形索引越界");points[c]=apply(transforms==null?matrix:transforms[i],positions[i],1);}
            var face=unit(cross(sub(points[1],points[0]),sub(points[2],points[0])));
            // Negative determinant mirrors winding. Keep front faces and normals consistent.
            boolean mirrored=transforms==null&&det(matrix)<0;
            for(int c:mirrored?new int[]{0,2,1}:new int[]{0,1,2}){
                int i=indices[at+c];double[] normal=normals==null?(mirrored?new double[]{-face[0],-face[1],-face[2]}:face):normal(transforms==null?matrix:transforms[i],normals[i]);
                for(double n:points[c])output.add(n);for(double n:normal)output.add(n);
                for(int axis=0;axis<2;axis++){double n=uv==null?0:uv[i][axis];if(n<0||n>1)throw error("原生图集模型的 UV 必须在 0..1 内，请在导出前展开重复贴图");output.add(n);}
                for(int axis=0;axis<4;axis++){
                    double vertexColor=colors==null||axis==3&&colors[i].length==3?1:colors[i][axis];
                    double color=factor[axis]*vertexColor;if(color<0||color>1)throw error("顶点颜色超出 0..1");
                    if(axis==3&&!materials.get(material).alpha().equals("BLEND")){
                        if(materials.get(material).alpha().equals("MASK")&&vertexColor!=1)throw error("裁切材质暂不支持顶点 alpha，请烘焙到贴图");
                        color=1;
                    }
                    output.add(color);
                }
            }
        }
        parts.add(new PublishedMesh.Part("node:"+node+"/primitive:"+primitive,material,output));
    }
    private double[][] skin(int nodeIndex,JsonObject attrs,int count,double[] nodeMatrix){
        var node=entry("nodes",nodeIndex);boolean has=attrs.has("JOINTS_0")||attrs.has("WEIGHTS_0");
        if(!node.has("skin")){if(has)throw error("骨骼通道没有所属 skin");return null;}
        if(!attrs.has("JOINTS_0")||!attrs.has("WEIGHTS_0"))throw error("蒙皮缺少 JOINTS_0 / WEIGHTS_0");
        var skin=entry("skins",integer(node,"skin",-1));var joints=arr(skin,"joints");
        if(joints.isEmpty()||joints.size()>128)throw error("每个蒙皮需 1–128 根骨骼");
        var inverse=skin.has("inverseBindMatrices")?accessor(integer(skin,"inverseBindMatrices",-1),16,false):null;
        if(inverse!=null&&inverse.length!=joints.size())throw error("逆绑定矩阵数量错误");
        var matrices=new double[joints.size()][];var seen=new HashSet<Integer>();
        for(int j=0;j<joints.size();j++){
            int joint=exact(joints.get(j));var world=worlds.get(joint);if(world==null||!seen.add(joint))throw error("骨骼不在默认场景或重复");
            matrices[j]=multiply(world,inverse==null?identity():inverse[j]);
        }
        var indices=accessor(integer(attrs,"JOINTS_0",-1),4,true);var weights=accessor(integer(attrs,"WEIGHTS_0",-1),4,false);
        if(indices.length!=count||weights.length!=count)throw error("蒙皮通道长度不一致");
        var result=new double[count][16];
        for(int v=0;v<count;v++){
            double sum=0;for(int c=0;c<4;c++){if(weights[v][c]<0||weights[v][c]>1||indices[v][c]<0||indices[v][c]>=joints.size())throw error("骨骼索引或权重无效");sum+=weights[v][c];}
            if(Math.abs(sum-1)>.01)throw error("骨骼权重总和需要为 1");
            for(int c=0;c<4;c++)for(int k=0;k<16;k++)result[v][k]+=matrices[(int)indices[v][c]][k]*weights[v][c]/sum;
            if(det(result[v])<=1e-12)throw error("蒙皮矩阵折叠或镜像，需在导出前应用负缩放");
        }
        return result;
    }
    private record Channel(int node,String path,String interpolation,double[][] times,double[][] values){}
    private PublishedMesh.Motion motion(JsonObject props,double[] min,double[] max,double extent,double scale,double[] rotation){
        var clips=arr(doc,"animations");int selected=integer(props,"modelAnimation",clips.isEmpty()?-1:0);
        if(selected==-1)return null;
        if(selected<0||selected>=clips.size())throw error("所选动画不存在，请重新选择");
        int rate=integer(props,"animationRate",20);if(rate<1||rate>20)throw error("动画采样率需 1–20 帧 / 秒");
        var clip=clips.get(selected).getAsJsonObject();var samplers=arr(clip,"samplers");var channels=new ArrayList<Channel>();var targets=new HashSet<String>();double duration=0;
        if(arr(clip,"channels").size()>512||samplers.size()>512)throw error("动画通道过多");
        for(var raw:arr(clip,"channels")){
            var channel=raw.getAsJsonObject();var target=obj(channel,"target");int node=integer(target,"node",-1);String path=str(target,"path","");
            if(!visited.contains(node)||entry("nodes",node).has("matrix")||!Set.of("translation","rotation","scale").contains(path)||!targets.add(node+":"+path))throw error("动画目标无效、重复或使用未支持的形变");
            int sample=integer(channel,"sampler",-1);if(sample<0||sample>=samplers.size())throw error("动画采样器不存在");var sampler=samplers.get(sample).getAsJsonObject();
            String interpolation=str(sampler,"interpolation","LINEAR");if(!Set.of("STEP","LINEAR","CUBICSPLINE").contains(interpolation))throw error("不支持该动画插值");
            var times=accessor(integer(sampler,"input",-1),1,false);var values=accessor(integer(sampler,"output",-1),path.equals("rotation")?4:3,false);
            if(times.length>2048||values.length!=times.length*(interpolation.equals("CUBICSPLINE")?3:1))throw error("动画关键帧数量无效");
            double previous=-1;for(var time:times){if(time[0]<0||time[0]<=previous||time[0]>60)throw error("动画时间须严格递增且不超过 60 秒");previous=time[0];}duration=Math.max(duration,previous);
            channels.add(new Channel(node,path,interpolation,times,values));
        }
        if(channels.isEmpty())throw error("所选动画没有通道");
        duration=Math.max(duration,1d/rate);int frameCount=Math.max(2,(int)Math.ceil(duration*rate));int vertices=parts.stream().mapToInt(p->p.vertices().size()/12).sum();
        if(frameCount>120||(long)vertices*frameCount>PublishedMesh.MAX_ANIMATED_VERTICES)throw error("动画超过 120 采样帧或 98304 顶点帧预算，请降低采样率、缩短片段或简化网格；未截断动画");
        var frames=new ArrayList<String>();
        for(int frame=0;frame<frameCount;frame++){
            double time=frame*duration/frameCount;var transforms=new HashMap<Integer,JsonObject>();
            for(var channel:channels){var node=transforms.computeIfAbsent(channel.node(),id->entry("nodes",id).deepCopy());var sample=sample(channel,time);var array=new JsonArray();for(double value:sample)array.add(value);node.add(channel.path(),array);}
            buildScene(transforms);var normal=normalize(parts,min,max,extent,scale,rotation);var bytes=ByteBuffer.allocate(vertices*24).order(ByteOrder.LITTLE_ENDIAN);
            for(var part:normal)for(int at=0;at<part.vertices().size();at+=12)for(int c=0;c<6;c++)bytes.putFloat(part.vertices().get(at+c).floatValue());
            frames.add(Base64.getEncoder().encodeToString(bytes.array()));
        }
        return new PublishedMesh.Motion(duration,frames);
    }
    private static double[] sample(Channel c,double time){
        int next=0;while(next<c.times().length&&c.times()[next][0]<=time)next++;
        int a=Math.max(0,next-1),b=Math.min(next,c.times().length-1);boolean cubic=c.interpolation().equals("CUBICSPLINE");
        var start=c.values()[cubic?a*3+1:a];var end=c.values()[cubic?b*3+1:b];var out=start.clone();
        if(a!=b&&!c.interpolation().equals("STEP")){
            double dt=c.times()[b][0]-c.times()[a][0],t=(time-c.times()[a][0])/dt;
            if(cubic){double t2=t*t,t3=t2*t;for(int k=0;k<out.length;k++)out[k]=(2*t3-3*t2+1)*start[k]+(t3-2*t2+t)*dt*c.values()[a*3+2][k]+(-2*t3+3*t2)*end[k]+(t3-t2)*dt*c.values()[b*3][k];}
            else if(c.path().equals("rotation")){
                double dot=0;for(int k=0;k<4;k++)dot+=start[k]*end[k];double sign=dot<0?-1:1;dot=Math.min(1,Math.abs(dot));
                double x=1-t,y=t;if(dot<.9995){double theta=Math.acos(dot),sin=Math.sin(theta);x=Math.sin((1-t)*theta)/sin;y=Math.sin(t*theta)/sin;}
                for(int k=0;k<4;k++)out[k]=x*start[k]+y*sign*end[k];
            }else for(int k=0;k<out.length;k++)out[k]=start[k]+(end[k]-start[k])*t;
        }
        if(c.path().equals("rotation")){double norm=Math.sqrt(Arrays.stream(out).map(v->v*v).sum());if(norm<1e-12)throw error("动画四元数无效");for(int k=0;k<4;k++)out[k]/=norm;}
        if(c.path().equals("scale")&&Arrays.stream(out).anyMatch(v->v<=0))throw error("动画缩放需为正值，请先应用镜像缩放");
        return out;
    }
    private int material(int index){
        if(materials.size()>=PublishedMesh.MAX_MATERIALS)throw error("模型材质超过 16 个");
        var material=index<0?new JsonObject():entry("materials",index);var pbr=obj(material,"pbrMetallicRoughness");
        if(material.has("extensions")||material.has("normalTexture")||material.has("occlusionTexture")||material.has("emissiveTexture")
                ||pbr.has("metallicRoughnessTexture")||material.has("emissiveFactor")&&Arrays.stream(vector(material,"emissiveFactor",new double[3])).anyMatch(x->x!=0))throw error("当前使用 MC 原生光照；法线、发光和 PBR 材质贴图尚未接通");
        AssetPayloads.PreparedAsset image=override;
        if(image!=null&&image.animation()!=null)throw error("模型基础贴图暂不接受动画图集，请使用网格动画或静态基础贴图");
        if(image==null&&pbr.has("baseColorTexture")){
            var info=obj(pbr,"baseColorTexture");if(integer(info,"texCoord",0)!=0||info.has("extensions"))throw error("只支持基础 TEXCOORD_0");
            var texture=entry("textures",integer(info,"index",-1));var source=entry("images",integer(texture,"source",-1));
            var asset=new JsonObject();asset.addProperty("kind","texture");asset.addProperty("name","model-image");
            if(source.has("uri"))asset.addProperty("data",str(source,"uri",""));
            else {var bytes=view(integer(source,"bufferView",-1));String mime=str(source,"mimeType","");if(!Set.of("image/png","image/jpeg").contains(mime))throw error("模型内贴图仅支持 PNG / JPEG");asset.addProperty("data","data:"+mime+";base64,"+Base64.getEncoder().encodeToString(bytes));}
            image=AssetPayloads.decodeModelTexture(asset,AssetPayloads.MAX_PIXELS-pixels);
        }
        if(image==null)image=AssetPayloads.modelWhiteTexture();
        pixels+=(long)image.width()*image.height();if(pixels>AssetPayloads.MAX_PIXELS)throw error("模型内贴图总像素超过 1677 万");
        String alpha=str(material,"alphaMode","OPAQUE");
        double alphaFactor=vector(pbr,"baseColorFactor",new double[]{1,1,1,1})[3],cutoff=number(material,"alphaCutoff",.5);
        if(alphaFactor<0||alphaFactor>1||cutoff<0||cutoff>1)throw error("材质透明度无效");
        image=AssetPayloads.modelAlpha(image,alpha,alphaFactor,cutoff);
        materials.add(new PublishedMesh.Material(Base64.getEncoder().encodeToString(image.bytes()),image.width(),image.height(),alpha,material.has("doubleSided")&&material.get("doubleSided").getAsBoolean()));
        return materials.size()-1;
    }
    private double[][] accessor(int index,int components,boolean indices){
        var cache=new Access(index,components,indices);var existing=accessors.get(cache);if(existing!=null)return existing;
        var accessor=entry("accessors",index);if(accessor.has("sparse"))throw error("稀疏访问器尚未支持");
        String type=str(accessor,"type","");int width=switch(type){case "SCALAR"->1;case "VEC2"->2;case "VEC3"->3;case "VEC4"->4;case "MAT4"->16;default->throw error("访问器类型不支持");};
        if(components==0?width!=3&&width!=4:width!=components)throw error("访问器向量维数错误");
        int count=integer(accessor,"count",-1),component=integer(accessor,"componentType",0),unit=switch(component){case 5120,5121->1;case 5122,5123->2;case 5125,5126->4;default->throw error("组件类型不支持");};
        boolean normalized=accessor.has("normalized")&&accessor.get("normalized").getAsBoolean();
        if(indices&&(!Set.of(5121,5123,5125).contains(component)||normalized))throw error("索引类型无效");
        if(count<1||count>PublishedMesh.MAX_TRIANGLES*3||(accessed+=count*width)>1_000_000)throw error("访问器容量超限");
        var view=entry("bufferViews",integer(accessor,"bufferView",-1));var bytes=view(integer(accessor,"bufferView",-1));
        int offset=integer(accessor,"byteOffset",0),stride=integer(view,"byteStride",width*unit);
        if(offset<0||offset%unit!=0||stride<width*unit||stride>252||stride%unit!=0||(long)offset+(long)(count-1)*stride+width*unit>bytes.length)throw error("访问器范围越界");
        var input=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);var result=new double[count][width];
        for(int i=0;i<count;i++)for(int c=0;c<width;c++){
            int at=offset+i*stride+c*unit;
            double value=switch(component){case 5120->input.get(at);case 5121->Byte.toUnsignedInt(input.get(at));case 5122->input.getShort(at);case 5123->Short.toUnsignedInt(input.getShort(at));case 5125->Integer.toUnsignedLong(input.getInt(at));default->input.getFloat(at);};
            if(normalized)value=switch(component){case 5120->Math.max(value/127,-1);case 5121->value/255;case 5122->Math.max(value/32767,-1);case 5123->value/65535;default->throw error("非法归一化类型");};
            if(!Double.isFinite(value)||indices&&value>Integer.MAX_VALUE||!indices&&Math.abs(value)>1_000_000)throw error("顶点包含无效或过大数值");result[i][c]=value;
        }accessors.put(cache,result);return result;
    }
    private byte[] view(int index){var view=entry("bufferViews",index);int buffer=integer(view,"buffer",-1),offset=integer(view,"byteOffset",0),length=integer(view,"byteLength",-1);if(buffer<0||buffer>=buffers.size()||offset<0||length<0||(long)offset+length>buffers.get(buffer).length)throw error("缓冲视图越界");return Arrays.copyOfRange(buffers.get(buffer),offset,offset+length);}
    private JsonObject entry(String name,int index){var list=arr(doc,name);if(index<0||index>=list.size())throw error(name+" 引用越界");return list.get(index).getAsJsonObject();}
    private void limit(String name,int limit){if(arr(doc,name).size()>limit)throw error(name+" 数量超限");}
    private static byte[] data(String uri,boolean image){int comma=uri.indexOf(',');if(comma<0||!uri.substring(0,comma).matches("data:application/(octet-stream|gltf-buffer|gltf\\+json|gltf-binary);base64")||uri.length()>MAX_INPUT*4/3+100)throw error("模型必须使用内嵌 base64，禁止外部文件和网址");try{return Base64.getDecoder().decode(uri.substring(comma+1));}catch(IllegalArgumentException bad){throw error("模型 base64 无效");}}
    private static JsonObject parse(byte[] bytes){
        // Bound nesting before Gson allocates the document (even unused extension fields).
        int depth=0;boolean string=false,escape=false;
        for(byte b:bytes){if(string){if(escape)escape=false;else if(b==92)escape=true;else if(b==34)string=false;}else if(b==34)string=true;else if(b==123||b==91){if(++depth>64)throw error("模型 JSON 嵌套过深");}else if(b==125||b==93)depth--;}
        try{return JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();}catch(RuntimeException bad){throw error("模型 JSON 无效");}
    }
    private static JsonArray arr(JsonObject o,String key){return o.has(key)?o.getAsJsonArray(key):new JsonArray();}
    private static JsonObject obj(JsonObject o,String key){return o.has(key)?o.getAsJsonObject(key):new JsonObject();}
    private static String str(JsonObject o,String key,String value){return o.has(key)?o.get(key).getAsString():value;}
    private static int integer(JsonObject o,String key,int value){return o.has(key)?exact(o.get(key)):value;}
    private static int exact(JsonElement element){try{return element.getAsBigDecimal().intValueExact();}catch(RuntimeException bad){throw error("索引必须为整数");}}
    private static double number(JsonObject o,String key,double value){double n=o.has(key)?o.get(key).getAsDouble():value;if(!Double.isFinite(n)||Math.abs(n)>1_000_000)throw error("数值无效");return n;}
    private static double[] vector(JsonObject o,String key,double[] fallback){if(!o.has(key))return fallback;var a=o.getAsJsonArray(key);if(a.size()!=fallback.length)throw error("变换维数错误");var out=new double[a.size()];for(int i=0;i<out.length;i++){out[i]=a.get(i).getAsDouble();if(!Double.isFinite(out[i])||Math.abs(out[i])>1_000_000)throw error("变换数值无效");}return out;}
    private static double[] identity(){return new double[]{1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1};}
    private static double[] transform(JsonObject node){
        if(node.has("matrix")){if(node.has("translation")||node.has("rotation")||node.has("scale"))throw error("matrix 与 TRS 不能同时使用");var m=vector(node,"matrix",identity());if(m[3]!=0||m[7]!=0||m[11]!=0||m[15]!=1)throw error("仅支持仿射变换");return m;}
        var q=vector(node,"rotation",new double[]{0,0,0,1});double norm=Arrays.stream(q).map(x->x*x).sum();if(Math.abs(norm-1)>.001)throw error("旋转四元数没有归一化");
        double x=q[0],y=q[1],z=q[2],w=q[3];var m=new double[]{1-2*y*y-2*z*z,2*x*y+2*z*w,2*x*z-2*y*w,0,2*x*y-2*z*w,1-2*x*x-2*z*z,2*y*z+2*x*w,0,2*x*z+2*y*w,2*y*z-2*x*w,1-2*x*x-2*y*y,0,0,0,0,1};
        var t=vector(node,"translation",new double[3]);var s=vector(node,"scale",new double[]{1,1,1});for(int c=0;c<3;c++){m[12+c]=t[c];for(int r=0;r<3;r++)m[c*4+r]*=s[c];}return m;
    }
    private static double[] rotation(double x,double y,double z){var result=identity();for(int axis=2;axis>=0;axis--){double angle=Math.toRadians(new double[]{x,y,z}[axis]),s=Math.sin(angle),c=Math.cos(angle);var m=identity();int a=(axis+1)%3,b=(axis+2)%3;m[a*4+a]=c;m[b*4+b]=c;m[a*4+b]=s;m[b*4+a]=-s;result=multiply(m,result);}return result;}
    private static double[] multiply(double[] a,double[] b){var out=new double[16];for(int c=0;c<4;c++)for(int r=0;r<4;r++)for(int k=0;k<4;k++)out[c*4+r]+=a[k*4+r]*b[c*4+k];return out;}
    private static double[] apply(double[] m,double[] v,double w){var out=new double[3];for(int r=0;r<3;r++)out[r]=m[r]*v[0]+m[4+r]*v[1]+m[8+r]*v[2]+m[12+r]*w;return out;}
    private static double[] sub(double[] a,double[] b){return new double[]{a[0]-b[0],a[1]-b[1],a[2]-b[2]};}
    private static double[] cross(double[] a,double[] b){return new double[]{a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]};}
    private static double[] unit(double[] a){double length=Math.sqrt(Arrays.stream(a).map(x->x*x).sum());if(length<1e-12)throw error("网格存在退化三角形或无效法线");return new double[]{a[0]/length,a[1]/length,a[2]/length};}
    private static double det(double[] m){return m[0]*(m[5]*m[10]-m[9]*m[6])-m[4]*(m[1]*m[10]-m[9]*m[2])+m[8]*(m[1]*m[6]-m[5]*m[2]);}
    private static double[] normal(double[] m,double[] n){double d=det(m);if(Math.abs(d)<1e-12)throw error("模型变换不可逆");double[] a={m[0],m[1],m[2]},b={m[4],m[5],m[6]},c={m[8],m[9],m[10]};var ca=cross(b,c);var cb=cross(c,a);var cc=cross(a,b);return unit(new double[]{(ca[0]*n[0]+cb[0]*n[1]+cc[0]*n[2])/d,(ca[1]*n[0]+cb[1]*n[1]+cc[1]*n[2])/d,(ca[2]*n[0]+cb[2]*n[1]+cc[2]*n[2])/d});}
    private static IllegalArgumentException error(String message){return new IllegalArgumentException("GLB / glTF："+message);}
}
