import * as THREE from 'three';
import { buildPlayer } from './player.js';
let catalog;
export function configureVanilla(value){catalog=value;}
const namespaced=id=>id.includes(':')?id:'minecraft:'+id;
function resolved(id,stack=[]){
 id=namespaced(id);if(stack.includes(id))throw Error('原版模型继承存在循环');const own=catalog.models[id];if(!own)throw Error('没有找到原版模型：'+id);
 if(own.parent?.includes('builtin/'))return {...own,builtin:own.parent};
 const parent=own.parent?resolved(own.parent,[...stack,id]):{};
 return {...parent,...own,textures:{...parent.textures,...own.textures},display:{...parent.display,...own.display}};
}
function textureId(model,ref){const seen=new Set();while(ref?.startsWith('#')){if(seen.has(ref))throw Error('贴图引用循环');seen.add(ref);ref=model.textures?.[ref.slice(1)];}if(!ref)throw Error('模型缺少贴图');return namespaced(ref);}
export function vanillaInfo(id,kind,variant){
 if(!catalog)throw Error('原版资源未加载');id=namespaced(id.trim());if(!id.startsWith('minecraft:'))throw Error('未载入此 Mod 的资源包');
 if(kind==='entity'){const entity=catalog.entityResources?.entities[id];if(!entity)throw Error('此生物尚未接入原版模型预览，可使用自定义模型');return {entity,variants:[],note:'原版静态基础姿态；不播放动作。装备为外观预览，不自动赋予防御或攻击能力。'};}
 let modelId=id.includes(':item/')||id.includes(':block/')?id:id.replace(':',kind==='block'?':block/':':item/');
 const state=kind==='block'?catalog.states[id]:null;
 let transform={};if(state?.variants){const key=Object.hasOwn(state.variants,variant)?variant:Object.keys(state.variants)[0];const v=state.variants[key];transform=Array.isArray(v)?v[0]:v;modelId=namespaced(transform.model);}
 // Multipart inventory models show the complete standalone shape (e.g. fence).
 if(!catalog.models[modelId]&&kind==='block'&&catalog.models[id.replace(':',':item/')])modelId=id.replace(':',':item/');
 let model=resolved(modelId);
 if(kind==='block'&&!model.elements?.length&&!Object.keys(model.textures||{}).some(k=>/^layer\d+$/.test(k))&&catalog.models[id.replace(':',':item/')]){modelId=id.replace(':',':item/');model=resolved(modelId);}
 if(state?.multipart&&!model.elements){modelId=id.replace(':',':item/');model=resolved(modelId);}
 const layers=Object.keys(model.textures||{}).filter(k=>/^layer\d+$/.test(k)).sort();
 if(model.builtin?.includes('entity'))throw Error('此对象使用原版特殊渲染器，暂不支持模型预览');
 if(!model.elements?.length&&!layers.length)throw Error('此对象没有可显示的普通模型');
 return {model,modelId,layers,transform,variants:state?.variants?Object.keys(state.variants):[],note:state?.multipart?'独立物品形态；不模拟相邻方块连接':model.overrides?.length?'默认形态；不模拟使用动作':model.elements?.some(e=>Object.values(e.faces||{}).some(f=>f.tintindex!==undefined))?'着色为示意；不模拟生物群系颜色':''};
}
export async function buildVanilla(asset){
 if(asset.kind==='player')return buildPlayer(asset);
 if(asset.kind==='entity')return buildEntity(asset);
 const {model,layers,transform}=vanillaInfo(asset.resource,asset.kind,asset.variant),root=new THREE.Group(),maps=new Map();
 async function material(ref,tint){const id=textureId(model,ref);if(!maps.has(id)){const url=catalog.textures[id];if(!url)throw Error('缺少原版贴图：'+id);const tex=await new THREE.TextureLoader().loadAsync(url);tex.colorSpace=THREE.SRGBColorSpace;tex.magFilter=THREE.NearestFilter;tex.minFilter=THREE.NearestFilter;tex.generateMipmaps=false;
 // Animated vertical strips use the first square frame in this static preview.
 if(tex.image.height>tex.image.width){tex.repeat.y=tex.image.width/tex.image.height;tex.offset.y=1-tex.repeat.y;}
 maps.set(id,tex);}return new THREE.MeshBasicMaterial({map:maps.get(id),side:THREE.DoubleSide,alphaTest:.1,color:tint===undefined?0xffffff:0x91bd59});}
 try{
 if(!model.elements?.length){for(const [i,key] of layers.entries()){const mesh=new THREE.Mesh(new THREE.PlaneGeometry(16,16),await material('#'+key));mesh.position.set(8,8,i*.02);root.add(mesh);}}
 else for(const el of model.elements){
  const [x,y,z]=el.from,[X,Y,Z]=el.to,group=new THREE.Group();
  const faces={north:[[X,y,z],[x,y,z],[X,Y,z],[x,Y,z]],south:[[x,y,Z],[X,y,Z],[x,Y,Z],[X,Y,Z]],west:[[x,y,z],[x,y,Z],[x,Y,z],[x,Y,Z]],east:[[X,y,Z],[X,y,z],[X,Y,Z],[X,Y,z]],up:[[x,Y,Z],[X,Y,Z],[x,Y,z],[X,Y,z]],down:[[x,y,z],[X,y,z],[x,y,Z],[X,y,Z]]};
  const defaults={north:[16-X,16-Y,16-x,16-y],south:[x,16-Y,X,16-y],west:[z,16-Y,Z,16-y],east:[16-Z,16-Y,16-z,16-y],up:[x,z,X,Z],down:[x,16-Z,X,16-z]};
  for(const [side,face] of Object.entries(el.faces||{})){if(!faces[side])continue;const geometry=new THREE.BufferGeometry();geometry.setAttribute('position',new THREE.Float32BufferAttribute(faces[side].flat(),3));geometry.setIndex([0,1,2,2,1,3]);const [u,v,U,V]=face.uv||defaults[side];let corners=[[u/16,1-V/16],[U/16,1-V/16],[U/16,1-v/16],[u/16,1-v/16]];const steps=(face.rotation||0)/90;for(let i=0;i<steps;i++)corners.push(corners.shift());geometry.setAttribute('uv',new THREE.Float32BufferAttribute([corners[0],corners[1],corners[3],corners[2]].flat(),2));geometry.computeVertexNormals();group.add(new THREE.Mesh(geometry,await material(face.texture,face.tintindex)));}
  if(el.rotation){const r=el.rotation,origin=new THREE.Vector3(...r.origin);for(const child of group.children)child.position.sub(origin);group.position.copy(origin);group.rotation[r.axis]=THREE.MathUtils.degToRad(r.angle);if(r.rescale){const scale=1/Math.cos(THREE.MathUtils.degToRad(r.angle));for(const axis of ['x','y','z'])if(axis!==r.axis)group.scale[axis]=scale;}}
  root.add(group);
 }
 root.rotation.x=-THREE.MathUtils.degToRad(transform.x||0);root.rotation.y=-THREE.MathUtils.degToRad(transform.y||0);root.updateMatrixWorld(true);return root;
 }catch(error){root.traverse(o=>{o.geometry?.dispose();o.material?.dispose();});for(const t of maps.values())t.dispose();throw error;}
}
async function buildEntity(asset){
 const {entity}=vanillaInfo(asset.resource,'entity'),root=new THREE.Group(),look=asset.entityLook||{},baby=look.entityAge==='baby'&&entity.baby,resources=catalog.entityResources;
 const parts=entity.parts.map((p,index)=>({...p,primary:index===0,model:baby&&resources.layers[p.model+'Baby']?p.model+'Baby':p.model}));
 const clothes=entity.villager?(namespaced(asset.resource).endsWith(':zombie_villager')?'zombie_villager':'villager'):null;
 if(clothes){const base=parts[0],profession=look.entityProfession||'none',biome=look.entityBiome||'plains',level=look.entityProfessionLevel||'stone';
  parts[0]={...base,overlays:['entity/'+clothes+'/type/'+biome,...(!baby&&profession!=='none'?['entity/'+clothes+'/profession/'+profession,...(profession==='nitwit'?[]:['entity/'+clothes+'/profession_level/'+level])]:[])]};}
 if(entity.armorFamily)for(const slot of ['head','chest','legs','feet']){const equipment=look['entityGear_'+slot];if(!equipment||equipment==='none')continue;const prefix='models/armor/'+equipment+'_layer_'+(slot==='legs'?2:1);parts.push({model:entity.armorFamily+'Armor_'+slot+(baby?'Baby':''),texture:prefix,wardrobe:true,opacity:1,...(equipment==='leather'?{color:0xa06540,overlays:[]}: {})});if(equipment==='leather')parts.push({model:entity.armorFamily+'Armor_'+slot+(baby?'Baby':''),texture:prefix+'_overlay',wardrobe:true,opacity:1});}
 // Override only the renderer's body skin. Secondary layers and held item meshes keep their own maps.
 try{for(const part of parts){const data=resources.layers[part.model];if(!data)throw Error('此组合缺少对应模型');const replacement=asset.entityLayers?.[nativeLayer(part.texture)];let url=part.primary&&asset.entitySkin?(asset.entityTexture?await firstFrame(asset.entityTexture):asset.entitySkin):replacement?await firstFrame(replacement):(part.wardrobe?resources.wardrobe:resources.textures)[part.texture];if(!url)throw Error('此组合缺少对应贴图');
 if(part.overlays?.length){const base=new Image();base.src=url;await base.decode();const canvas=document.createElement('canvas');canvas.width=base.width;canvas.height=base.height;const ctx=canvas.getContext('2d');ctx.drawImage(base,0,0);for(const overlay of part.overlays){const replacement=asset.entityLayers?.[nativeLayer(overlay)];const src=replacement?await firstFrame(replacement):resources.wardrobe[overlay];if(!src)throw Error('缺少服装：'+overlay);const image=new Image();image.src=src;await image.decode();ctx.drawImage(image,0,0,canvas.width,canvas.height);}url=canvas.toDataURL();}
 const texture=await new THREE.TextureLoader().loadAsync(url);texture.colorSpace=THREE.SRGBColorSpace;texture.magFilter=THREE.NearestFilter;texture.minFilter=THREE.NearestFilter;texture.generateMipmaps=false;
 const geometry=new THREE.BufferGeometry();geometry.setAttribute('position',new THREE.Float32BufferAttribute(data.positions,3));geometry.setAttribute('uv',new THREE.Float32BufferAttribute(data.uv,2));const indices=[];for(let i=0;i<data.positions.length/3;i+=4)indices.push(i,i+1,i+2,i,i+2,i+3);geometry.setIndex(indices);geometry.computeVertexNormals();
 const material=new THREE.MeshStandardMaterial({map:texture,color:part.color||0xffffff,roughness:1,side:THREE.DoubleSide,alphaTest:.1,transparent:part.opacity<1,opacity:part.opacity});root.add(new THREE.Mesh(geometry,material));}
 if(entity.armorFamily)for(const [slot,sign] of [['mainhand',-1],['offhand',1]]){const resource=look['entityGear_'+slot];if(!resource||resource==='none')continue;const hand=await buildVanilla({resource,kind:'item'});hand.position.set(-8,-8,-8);const holder=new THREE.Group();holder.add(hand);holder.scale.setScalar(1/24);holder.rotation.z=-sign*.25;holder.position.set(sign*.42,-.65,.15);if(baby){holder.scale.multiplyScalar(.5);holder.position.multiplyScalar(.5);holder.position.y-=.75;}root.add(holder);}
 // Keep a stable adult frame: a baby must visibly become smaller, not auto-fit back to adult size.
 const points=resources.layers[entity.parts[0].model].positions,box=new THREE.Box3();for(let i=0;i<points.length;i+=3)box.expandByPoint(new THREE.Vector3(points[i],points[i+1],points[i+2]));root.userData.previewFrame=box;return root;
 }catch(error){root.traverse(o=>{o.geometry?.dispose();o.material?.map?.dispose();o.material?.dispose();});throw error;}
}
function nativeLayer(path){
 if(path.startsWith('models/armor/'))return path.includes('_layer_2')?'armorInner':'armorOuter';
 if(path.includes('/type/'))return 'biome';if(path.includes('/profession_level/'))return 'badge';if(path.includes('/profession/'))return 'profession';
 if(path.endsWith('sheep_fur'))return 'wool';if(path.endsWith('_collar'))return 'collar';if(path.endsWith('_saddle'))return 'saddle';if(path.endsWith('_eyes'))return 'eyes';return null;
}
async function firstFrame(asset){
 if(!asset.animation)return asset.data;
 const image=new Image();image.src=asset.data;await image.decode();const a=asset.animation,canvas=document.createElement('canvas');canvas.width=a.frameWidth;canvas.height=a.frameHeight;canvas.getContext('2d').drawImage(image,0,0,a.frameWidth,a.frameHeight,0,0,a.frameWidth,a.frameHeight);return canvas.toDataURL();
}
