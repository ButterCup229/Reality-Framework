const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const read=file=>fs.readFileSync(path.join(__dirname,file),'utf8');
const skin={id:'skin',kind:'texture',name:'Custom body',data:'data:image/png;base64,Qk9EWQ=='};
const mesh={id:'mesh',kind:'model',name:'Custom model',data:'data:application/octet-stream;base64,TUVTSA=='};
const entity={id:'entity',type:'object',kind:'entity',name:'Entity',props:{appearance:'minecraft:sheep',textureAsset:skin.id}};
const ui={cAbilities:{},cPassiveAbilities:[],cMountPresets:[],model:{assets:[skin,mesh],canvas:{boards:[{nodes:[entity]}]}},entity,document:{addEventListener(){}},window:{addEventListener(){}},
  root:{addEventListener(){}},MutationObserver:class{observe(){}},IntersectionObserver:class{observe(){} unobserve(){} disconnect(){}},esc:String,RFVanillaData:{},
  // Test the offline fallback mesh builder, not the separately tested native preview transport.
  cGameObjectPreview:()=>'',
  RFAssetViewer:{configureVanilla(){},vanillaInfo(resource){if(resource.startsWith('other:'))throw Error('no local model');return {variants:[],note:'Static pose'};}}};
vm.createContext(ui);for(const file of ['features/assets/canvas-assets.js','features/assets/canvas-appearance-cards.js','features/assets/canvas-vanilla.js'])vm.runInContext(read(file),ui);
const run=source=>vm.runInContext(source,ui);
let html=run('cAssetPreview(entity,false)');assert.match(html,/data-asset-model="vanilla"/);assert.match(html,/data-preview-static/);
assert.doesNotMatch(html,/data-preview-interactive|data-asset-skin=/,'entity override must not use the all-mesh GLB skin path');
html=run('cAssetPreview(entity,true)');assert.match(html,/data-preview-interactive/);assert.match(html,/自定义主体贴图/);assert.match(html,/不.*播放动作|不会播放动作/);
let value=run('cVanillaAsset(entity)');assert.equal(value.entitySkin,skin.data);const previousKey=value.data;
skin.data='data:image/png;base64,TkVX';assert.notEqual(run('cVanillaAsset(entity).data'),previousKey,'edited/converted image contents invalidate cached geometry skin');
entity.props.appearance='other:mob';html=run('cAssetPreview(entity,true)');assert.match(html,/平面贴图/);assert.match(html,/不代表目标 UV/);assert.doesNotMatch(html,/<canvas/);
entity.props.appearance='minecraft:sheep';entity.props.modelAsset=mesh.id;
html=run('cAssetPreview(entity,true)');assert.match(html,/data-asset-model="mesh"/);assert.equal(run('cVanillaAsset(entity).entitySkin'),'','draft custom models keep the existing separate preview path');
delete entity.props.modelAsset;
for(const kind of ['item','block']){entity.kind=kind;assert.equal(run('cVanillaAsset(entity).entitySkin'),'');assert.match(run('cAssetPreview(entity,true)'),/<img/);}
entity.kind='entity';delete entity.props.textureAsset;assert.equal(run('cVanillaAsset(entity).entitySkin'),'');assert.match(run('cAssetPreview(entity,false)'),/原版模型预览/);

// Exercise the real entity mesh builder without WebGL or browser automation.
const THREE=require(path.join(__dirname,'tools/asset-viewer/node_modules/three'));
const CUSTOM='data:image/png;base64,Q1VTVE9N',loaded=[],composites=[];
class PreviewImage{constructor(){this.width=64;this.height=64;}async decode(){if(this.src===CUSTOM){this.width=128;this.height=128;}}}
const scene={THREE:{...THREE,TextureLoader:class{async loadAsync(url){loaded.push(url);return new THREE.Texture({src:url});}}},Image:PreviewImage,
  document:{createElement(tag){assert.equal(tag,'canvas');const calls=[],canvas={width:0,height:0,getContext(){return {drawImage(image,...args){calls.push({src:image.src,args});}};},toDataURL(){const result={width:canvas.width,height:canvas.height,calls};composites.push(result);return 'composite:'+composites.length;}};return canvas;}}};
vm.createContext(scene);vm.runInContext(read('tools/asset-viewer/vanilla.js').replace(/^import .*;\r?\n/gm,'').replaceAll('export ',''),scene);
const geometry={positions:[0,0,0,1,0,0,1,1,0,0,1,0],uv:[0,0,1,0,1,1,0,1]};
const resources={entities:{
  'minecraft:sheep':{parts:[{model:'Body',texture:'body',opacity:1},{model:'Fur',texture:'fur',opacity:1}],baby:true},
  'minecraft:villager':{parts:[{model:'Body',texture:'villager',opacity:1}],baby:true,villager:true,armorFamily:'Humanoid'}},
  layers:Object.fromEntries(['Body','BodyBaby','Fur','HumanoidArmor_head'].map(key=>[key,geometry])),
  textures:{body:'original:body',fur:'original:fur',villager:'original:villager'},wardrobe:{
    'models/armor/iron_layer_1':'original:iron',
    'entity/villager/type/plains':'original:plains',
    'entity/villager/profession/librarian':'original:librarian',
    'entity/villager/profession_level/stone':'original:stone'}};
scene.catalogValue={entityResources:resources,models:{'minecraft:item/stick':{textures:{layer0:'minecraft:item/stick'}}},textures:{'minecraft:item/stick':'original:stick'},states:{}};
vm.runInContext('configureVanilla(catalogValue)',scene);
const build=asset=>{scene.asset=asset;return vm.runInContext('buildVanilla(asset)',scene);};
(async()=>{
  let root=await build({kind:'entity',resource:'minecraft:sheep',entitySkin:CUSTOM});
  assert.equal(root.children[0].material.map.image.src,CUSTOM);assert.equal(root.children[1].material.map.image.src,'original:fur');
  assert.deepEqual(Array.from(root.children[0].geometry.attributes.uv.array),geometry.uv,'use the existing exported model UV, not a generated box map');
  root=await build({kind:'entity',resource:'minecraft:sheep',entitySkin:CUSTOM,entityTexture:{data:CUSTOM,animation:{frameWidth:16,frameHeight:16,ticks:[1,1]}}});
  assert.equal(composites.at(-1).width,16);assert.equal(composites.at(-1).height,16);
  assert.deepEqual(composites.at(-1).calls[0].args,[0,0,16,16,0,0,16,16],'static preview uses first body frame, never the entire animation sheet');
  root=await build({kind:'entity',resource:'minecraft:sheep',entitySkin:CUSTOM,entityLook:{entityAge:'baby'}});
  assert.equal(root.children[0].material.map.image.src,CUSTOM);assert.equal(root.children[1].material.map.image.src,'original:fur');
  root=await build({kind:'entity',resource:'minecraft:villager',entitySkin:CUSTOM,entityLook:{entityProfession:'librarian',entityGear_head:'iron',entityGear_mainhand:'minecraft:stick'}});
  const composite=composites.at(-1);assert.equal(composite.width,128);assert.equal(composite.height,128);
  assert.equal(composite.calls[0].src,CUSTOM);assert.deepEqual(composite.calls.slice(1).map(row=>row.src),['original:plains','original:librarian','original:stone']);
  for(const row of composite.calls.slice(1))assert.deepEqual(row.args,[0,0,128,128],'wardrobe stays aligned when custom texture resolution differs');
  assert.equal(root.children[1].material.map.image.src,'original:iron','armor is not replaced by the body skin');
  const held=[];root.children[2].traverse(object=>{if(object.isMesh)held.push(object.material.map.image.src);});assert.deepEqual(held,['original:stick']);
  root=await build({kind:'entity',resource:'minecraft:villager',entitySkin:CUSTOM,entityLook:{entityAge:'baby',entityProfession:'librarian'}});
  assert.deepEqual(composites.at(-1).calls.map(row=>row.src),[CUSTOM,'original:plains'],'baby keeps biome clothing but hides profession/level');
  root=await build({kind:'entity',resource:'minecraft:sheep'});assert.equal(root.children[0].material.map.image.src,'original:body');
  console.log('PASS entity texture preview: body-only native UV, static card/interactive inspector, fallback label, cache invalidation, secondary/armor/held/clothing layers and baby preview');
})().catch(error=>{console.error(error);process.exitCode=1;});
