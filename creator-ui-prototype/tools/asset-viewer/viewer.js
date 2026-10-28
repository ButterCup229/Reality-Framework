import * as THREE from 'three';
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';
import { buildVanilla } from './vanilla.js';
export { configureVanilla, vanillaInfo } from './vanilla.js';
let renderer;
function getRenderer(){if(!renderer){renderer=new THREE.WebGLRenderer({alpha:true,antialias:true,preserveDrawingBuffer:true});renderer.setPixelRatio(1);renderer.outputColorSpace=THREE.SRGBColorSpace;renderer.setSize(400,260);}return renderer;}
function documentOf(bytes){
 if(bytes.byteLength>1_200_000)throw Error('模型超过本版单份导入容量（1.2 MB）');
 const view=new DataView(bytes);
 if(bytes.byteLength>=12&&view.getUint32(0,true)===0x46546c67){
  if(view.getUint32(4,true)!==2||view.getUint32(8,true)!==bytes.byteLength)throw Error('GLB 文件头无效');
  let json=null;for(let at=12;at<bytes.byteLength;){if(at+8>bytes.byteLength)throw Error('GLB 数据不完整');const size=view.getUint32(at,true),type=view.getUint32(at+4,true);if(at+8+size>bytes.byteLength)throw Error('GLB 分块损坏');if(type===0x4e4f534a)json=JSON.parse(new TextDecoder().decode(new Uint8Array(bytes,at+8,size)).trim());at+=8+size;}
  if(!json)throw Error('GLB 缺少模型描述');return {json,binary:true};
 }
 return {json:JSON.parse(new TextDecoder().decode(bytes)),binary:false};
}
const embedded=/^data:(?:application\/(?:octet-stream|gltf-buffer)|image\/(?:png|jpeg|webp));base64,[A-Za-z0-9+/]*={0,2}$/;
function validate(json){
 if(json.asset?.version!=='2.0')throw Error('只支持 glTF 2.0 / GLB 2.0');
 const unsupported=new Set(['KHR_draco_mesh_compression','EXT_meshopt_compression','KHR_texture_basisu']);
 if([...(json.extensionsUsed||[]),...(json.extensionsRequired||[])].some(x=>unsupported.has(x)))throw Error('本版预览不支持 Draco / Meshopt / KTX2 压缩，请导出未压缩 GLB');
 if((json.nodes?.length||0)>512||(json.meshes?.length||0)>256||(json.materials?.length||0)>128||(json.images?.length||0)>32)throw Error('模型结构过于复杂，请简化后导入');
 let vertices=0;for(const a of json.accessors||[]){if(!Number.isSafeInteger(a.count)||a.count<0||a.count>300000)throw Error('模型顶点数量超限');vertices+=a.count;if(vertices>600000)throw Error('模型顶点数量超限');}
 for(const b of json.buffers||[])if(!Number.isSafeInteger(b.byteLength)||b.byteLength<0||b.byteLength>4_000_000)throw Error('模型缓冲容量无效');
 for(const v of [...(json.buffers||[]),...(json.images||[])])if(v.uri&&!embedded.test(v.uri))throw Error('模型引用了外部文件，请将 glTF、bin 和贴图一起选择，或导出内嵌 GLB');
 const seen=new Set(),path=new Set();function visit(i){if(path.has(i))throw Error('模型节点存在循环');if(seen.has(i))return;if(!Number.isInteger(i)||!json.nodes?.[i])throw Error('模型节点引用无效');path.add(i);for(const child of json.nodes[i].children||[])visit(child);path.delete(i);seen.add(i);}for(let i=0;i<(json.nodes?.length||0);i++)visit(i);
}
export function companionFile(reference,companions){
 const uri=decodeURIComponent(reference).replaceAll('\\','/');
 if(/^(?:[a-z]+:|\/)/i.test(uri)||uri.split('/').includes('..'))throw Error('不允许外部网址或上级路径：'+uri);
 const exact=companions.filter(f=>(f.webkitRelativePath||f.name)===uri);
 const matches=exact.length?exact:companions.filter(f=>f.name===uri.split('/').at(-1));
 if(matches.length>1)throw Error('配套文件重名，无法确定：'+uri+'；请改为内嵌 GLB');
 if(!matches.length)throw Error('缺少配套文件：'+uri+'；请一起选择');
 return matches[0];
}
export async function prepare(bytes,companions){
 const {json,binary}=documentOf(bytes);
 for(const entry of [...(json.buffers||[]),...(json.images||[])])if(entry.uri&&!embedded.test(entry.uri)){
  if(binary)throw Error('GLB 含外部依赖，请导出内嵌贴图的 GLB');
  const file=companionFile(entry.uri,companions);
  if(file.size>1_200_000)throw Error('配套文件超过 1.2 MB');
  const data=new Uint8Array(await file.arrayBuffer());let raw='';for(let i=0;i<data.length;i+=8192)raw+=String.fromCharCode(...data.subarray(i,i+8192));
  const type=/\.png$/i.test(file.name)?'image/png':/\.jpe?g$/i.test(file.name)?'image/jpeg':/\.webp$/i.test(file.name)?'image/webp':'application/octet-stream';entry.uri=`data:${type};base64,${btoa(raw)}`;
 }
 validate(json);return binary?bytes:new TextEncoder().encode(JSON.stringify(json)).buffer;
}
function dataBytes(url){const raw=atob(url.slice(url.indexOf(',')+1)),bytes=new Uint8Array(raw.length);for(let i=0;i<raw.length;i++)bytes[i]=raw.charCodeAt(i);return bytes.buffer;}
// Source node + primitive indexes stay stable across reloads, including duplicate names
// and several nodes instancing the same mesh. Never use Three.js UUIDs as saved IDs.
export function parts(asset){
 const {json}=documentOf(dataBytes(asset.data));validate(json);
 const selected=json.scenes?.[json.scene??0];const reachable=new Set();
 const visit=i=>{if(reachable.has(i))return;reachable.add(i);for(const child of json.nodes?.[i]?.children||[])visit(child);};
 for(const i of selected?.nodes||[])visit(i);
 const rows=[];
 for(const i of reachable){const node=json.nodes[i],mesh=json.meshes?.[node?.mesh];if(!mesh)continue;
  for(const [p,primitive] of (mesh.primitives||[]).entries()){
   if(![4,5,6].includes(primitive.mode??4))continue;
   const material=json.materials?.[primitive.material];
   rows.push({id:`node:${i}/primitive:${p}`,name:node.name||mesh.name||`部件 ${i+1}`,node:i,primitive:p,
    material:material?.name||'未命名材质',transparent:material?.alphaMode==='BLEND'||material?.alphaMode==='MASK'||(material?.extensions?.KHR_materials_transmission?.transmissionFactor||0)>0});
  }
 }
 return rows;
}
export function clips(asset){return (documentOf(dataBytes(asset.data)).json.animations||[]).map((a,i)=>({index:i,name:a.name||`动画 ${i+1}`}));}
function dispose(root){const geometries=new Set(),materials=new Set(),textures=new Set();root.traverse(o=>{if(o.geometry)geometries.add(o.geometry);for(const m of o.material?Array.isArray(o.material)?o.material:[o.material]:[]){materials.add(m);for(const v of Object.values(m))if(v?.isTexture)textures.add(v);}});geometries.forEach(g=>g.dispose());textures.forEach(t=>{t.source?.data?.close?.();t.dispose();});materials.forEach(m=>m.dispose());}
const models=new Map();
async function load(asset){
 const key=asset.data+JSON.stringify(asset.animation||null);if(models.has(key))return models.get(key);
 if(asset.kind==='texture'){
  const map=await new THREE.TextureLoader().loadAsync(asset.data);map.colorSpace=THREE.SRGBColorSpace;map.magFilter=THREE.NearestFilter;map.minFilter=THREE.NearestFilter;map.generateMipmaps=false;
  if(asset.animation)map.userData.rfAnimation={...asset.animation,width:asset.width,height:asset.height};
  const size=new THREE.Vector3(asset.animation?.frameWidth||asset.width,asset.animation?.frameHeight||asset.height,0),root=new THREE.Mesh(new THREE.PlaneGeometry(size.x,size.y),new THREE.MeshBasicMaterial({map,side:THREE.DoubleSide,transparent:true}));
  const result={root,size,center:new THREE.Vector3(),extent:Math.max(size.x,size.y),animations:0};models.set(key,result);trimModels();return result;
 }
 if(asset.vanilla){const root=await buildVanilla(asset);const box=new THREE.Box3().setFromObject(root);if(root.userData.previewFrame)box.union(root.userData.previewFrame);const size=box.getSize(new THREE.Vector3()),center=box.getCenter(new THREE.Vector3()),extent=Math.max(size.x,size.y,size.z);const value={root,size,center,extent,animations:0};models.set(key,value);trimModels();return value;}
 const bytes=dataBytes(asset.data);validate(documentOf(bytes).json);
 const manager=new THREE.LoadingManager();manager.setURLModifier(url=>{if(!url.startsWith('blob:')&&!embedded.test(url))throw Error('预览禁止访问外部资源');return url;});
 const loader=new GLTFLoader(manager);
 // Capture mappings before GLTFLoader prunes associations separately for each scene.
 loader.register(parser=>({name:'REALITY_window_parts',loadNode(index){return parser.loadNode(index).then(node=>{
  node.traverse(o=>{if(!o.isMesh)return;const primitive=parser.associations.get(o)?.primitives;
   let owner=o;while(owner&&parser.associations.get(owner)?.nodes===undefined)owner=owner.parent;
   if(parser.associations.get(owner)?.nodes===index&&primitive!==undefined)o.userData.rfPeekPart=`node:${index}/primitive:${primitive}`;
  });return node;
 });}}));
 const result=await loader.parseAsync(bytes,'');
 let oversized=false;result.scene.traverse(o=>{for(const m of o.material?Array.isArray(o.material)?o.material:[o.material]:[])for(const value of Object.values(m))if(value?.isTexture){const source=value.source?.data;if(source?.width>4096||source?.height>4096)oversized=true;}});
 if(oversized){dispose(result.scene);throw Error('模型内贴图最大支持 4096 × 4096');}
 const box=new THREE.Box3().setFromObject(result.scene),size=box.getSize(new THREE.Vector3()),center=box.getCenter(new THREE.Vector3()),extent=Math.max(size.x,size.y,size.z);
 if(!Number.isFinite(extent)||extent<=0){dispose(result.scene);throw Error('模型没有可预览的三维网格');}
 const value={root:result.scene,size,center,extent,animations:result.animations.length,clips:result.animations,mixer:new THREE.AnimationMixer(result.scene)};
 models.set(key,value);trimModels();return value;
}
function trimModels(){while(models.size>6){const first=models.keys().next().value;dispose(models.get(first).root);models.delete(first);}}
const textures=new Map();async function texture(asset){if(!asset)return null;if(textures.has(asset.data))return textures.get(asset.data);const t=await new THREE.TextureLoader().loadAsync(asset.data);t.colorSpace=THREE.SRGBColorSpace;t.flipY=false;textures.set(asset.data,t);while(textures.size>8){const first=textures.keys().next().value;textures.get(first).dispose();textures.delete(first);}return t;}
export async function inspect(asset){const m=await load(asset);return {animations:m.animations,dimensions:m.size.toArray()};}
export async function draw(canvas,asset,skin,options={}){
 const m=await load(asset),map=await texture(skin);if(!canvas.isConnected)return;
 m.root.traverse(o=>{for(const material of o.material?Array.isArray(o.material)?o.material:[o.material]:[]){const texture=material.map,a=texture?.userData.rfAnimation;if(!a)continue;let t=Math.floor((options.animationTime||0)*20)%a.ticks.reduce((x,y)=>x+y,0),frame=0;while(frame<a.ticks.length-1&&t>=a.ticks[frame])t-=a.ticks[frame++];const columns=a.width/a.frameWidth;texture.repeat.set(a.frameWidth/a.width,a.frameHeight/a.height);texture.offset.set(frame%columns/columns,1-(Math.floor(frame/columns)+1)*a.frameHeight/a.height);}});
 const clip=m.clips?.[options.animation??0];if(clip){m.mixer.stopAllAction();m.mixer.clipAction(clip).play();m.mixer.setTime(options.animationTime||0);m.root.updateMatrixWorld(true);}
 const r=getRenderer(),scene=new THREE.Scene();scene.add(new THREE.HemisphereLight(0xd7efff,0x777777,2.5));const light=new THREE.DirectionalLight(0xffffff,3);light.position.set(3,5,4);scene.add(light);
 const pivot=new THREE.Group(),normal=new THREE.Group(),factor=2/m.extent,visualScale=options.visualScale??1;
 normal.scale.setScalar(factor*visualScale);normal.position.copy(m.center).multiplyScalar(-factor*visualScale);
 if(options.entity)normal.position.y=-(m.center.y-m.size.y/2)*factor*visualScale-m.size.y/2*factor;
 normal.add(m.root);pivot.add(normal);scene.add(pivot);
 let bodyLines;if(options.body){const width=options.body.width*factor,height=options.body.height*factor;if(!Number.isFinite(Math.fround(width))||!Number.isFinite(Math.fround(height)))throw Error('尺寸超出图形预览精度，配置未被自动缩小');const box=new THREE.BoxGeometry(width,height,width);bodyLines=new THREE.LineSegments(new THREE.EdgesGeometry(box),new THREE.LineBasicMaterial({color:0xffa32b,depthTest:false,transparent:true}));box.dispose();bodyLines.position.y=height/2-m.size.y/2*factor;bodyLines.renderOrder=10;scene.add(bodyLines);}
 pivot.rotation.set(options.rx||0,options.ry||0,options.rz||0);
 const originals=[],peekParts=new Set(options.peekParts||[]);
 m.root.traverse(o=>{if(!o.isMesh)return;const selected=peekParts.has(o.userData.rfPeekPart);if(!map&&!selected)return;
  originals.push([o,o.material]);const materials=(Array.isArray(o.material)?o.material:[o.material]).map(source=>{
   const material=source.clone();if(map)material.map=map;
   if(selected){material.color?.set(0x19dada);material.emissive?.set(0x087c7c);material.emissiveIntensity=.8;material.opacity=1;material.transparent=false;material.depthWrite=true;material.transmission=0;material.alphaTest=Math.max(material.alphaTest||0,.01);}
   return material;
  });o.material=Array.isArray(o.material)?materials:materials[0];
 });
 const camera=new THREE.PerspectiveCamera(35,400/260,.01,100);const yaw=options.yaw??.6,pitch=options.pitch??.25,distance=4.2/(options.zoom||1);camera.position.set(Math.sin(yaw)*Math.cos(pitch)*distance,Math.sin(pitch)*distance,Math.cos(yaw)*Math.cos(pitch)*distance);camera.lookAt(0,0,0);
 try{r.render(scene,camera);canvas.width=400;canvas.height=260;const ctx=canvas.getContext('2d');ctx.clearRect(0,0,400,260);ctx.drawImage(r.domElement,0,0);canvas.dataset.previewReady='true';}
 finally{if(clip){m.mixer.stopAllAction();m.root.updateMatrixWorld(true);}for(const [o,original] of originals){for(const material of Array.isArray(o.material)?o.material:[o.material])material.dispose();o.material=original;}normal.remove(m.root);if(bodyLines){bodyLines.geometry.dispose();bodyLines.material.dispose();}}
}
export function clear(){for(const m of models.values())dispose(m.root);models.clear();for(const t of textures.values())t.dispose();textures.clear();}
