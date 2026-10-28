// Build-time source boundaries; no game, network, or runtime-file access.
const fs=require('node:fs'),path=require('node:path');
const layers={
 core:['content','appearance','player','media','effect','script','rule','graph','trigger'],
 common:['authoring','building','content','editor','assets','trigger','effect','player','media','variables','rule','script','graph','schema'],
 neoforge:['building','content','editor','trigger','player','media','variables','rule','script','effect','render']
};
const uiFeatures=new Set(['assets','building','conditions','content','effects','media','player','scripts','triggers','variables','workspace','world']);
const roots=[['core','core'],['common','common'],['neoforge','versions/neoforge-1.21.1'],['neoforge','compat/neoforge-1.21.1'],['scriptworker','script-worker']];
function files(dir){return fs.existsSync(dir)?fs.readdirSync(dir,{withFileTypes:true}).flatMap(e=>e.isDirectory()?files(path.join(dir,e.name)):[path.join(dir,e.name)]):[];}
// Keep strings intact (qualified reflective names also need migration).
function code(text){return text.replace(/"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|\/\*[\s\S]*?\*\/|\/\/[^\n]*/g,s=>s.startsWith('/')?' ':s);}
function inspect(root,ui){
 const errors=[],types=new Set(),javaFiles=[];
 const error=(file,why)=>errors.push(`${file}: ${why}`);
 for(const [layer,dir] of roots) for(const set of ['main','test']){
  const src=path.join(root,dir,'src',set,'java');
  for(const file of files(src).filter(f=>f.endsWith('.java'))){
   const rel=path.relative(src,file).replaceAll('\\','/'),text=code(fs.readFileSync(file,'utf8')),pkg=text.match(/\bpackage\s+([\w.]+)\s*;/)?.[1];
   if(!pkg){error(file,'missing package');continue;}
   const expected=pkg.replaceAll('.','/')+'/'+path.basename(file);
   if(rel!==expected)error(file,`package/path mismatch (${expected})`);
   const identity=layer+':'+set+':'+pkg+'.'+path.basename(file,'.java');
   if(types.has(identity))error(file,'duplicate type');types.add(identity);
   const prefix=`com.reality.${layer}.creator`;
   if(pkg===prefix)error(file,'creator root must delegate to a feature');
   if(pkg.startsWith(prefix+'.')&&!layers[layer]?.includes(pkg.slice(prefix.length+1).split('.')[0]))error(file,'unknown feature');
   if(/\bItemBlueprintStore\.(JSON|validateVisualAssetReferences|MAX_VISUAL_ASSETS|MAX_VISUAL_ASSET_PIXELS)\b/.test(text))error(file,'use schema.CreatorJson or assets.VisualAssetBudget');
   if(/\bBlockInstanceOverrideStore\.validateRealAncestors\b/.test(text))error(file,'use path.SafePathAncestors');
   if(set==='main'){
    if(['core','common','scriptworker'].includes(layer)&&/\b(?:net\.minecraft|net\.neoforged|com\.mojang|com\.reality\.neoforge)\./.test(text))error(file,'platform dependency in portable layer');
    if(layer==='core'&&/\b(?:com\.google\.gson|com\.reality\.(?:common|scriptworker)|org\.graalvm)\./.test(text))error(file,'core depends on implementation layer');
    if(layer==='scriptworker'&&/\bcom\.reality\.(?:core|common|neoforge)\./.test(text))error(file,'isolated worker depends on game');
    if(/^com\.reality\.common\.creator\.(schema|graph|assets)(?:\.|$)/.test(pkg)&&/\bcom\.reality\.common\.creator\.(?:authoring|content|editor)\./.test(text))error(file,'shared contract depends on feature coordinator/store');
    if(layer==='neoforge'&&!pkg.endsWith('.player')&&!/GameTests|Smoke/.test(file)&&/\b(?:PlayerDisplayEvents|PlayerBehaviorTimedEvents|PlayerBehaviorEvents|PlayerObjectRuntime)\.(?:start|stop|refresh|clear|tick|ready)\(/.test(text))error(file,'use player.PlayerRuleRuntime lifecycle boundary');
   }
   javaFiles.push(file);
  }
 }
 const manifestPath=path.join(ui,'ui-modules.json');
 let manifest;
 try{manifest=JSON.parse(fs.readFileSync(manifestPath,'utf8'));}catch(e){error(manifestPath,e.message);return {errors,javaFiles:javaFiles.length,uiModules:0};}
 const listed=[manifest.entry,...(manifest.engines||[]),...(manifest.authoring||[]),...Object.values(manifest.sections||{}),...(manifest.styles||[]),...(manifest.support||[])];
 const seen=new Set();
 for(const name of listed){
  if(typeof name!=='string'||name.includes('..')||path.isAbsolute(name)){error(manifestPath,'invalid module path');continue;}
  if(seen.has(name))error(name,'duplicate UI module');seen.add(name);
  if(!fs.existsSync(path.join(ui,name)))error(name,'missing UI module');
  if(name.startsWith('features/')&&!uiFeatures.has(name.split('/')[1]))error(name,'unknown UI feature');
  // Vendor bundle, build entry, data and HTML remain at the root. Live features do not.
  if(/\.(?:js|cjs|css)$/.test(name)&&!name.startsWith('features/')&&!['asset-viewer.bundle.js','build-ui.cjs'].includes(name))error(name,'live UI implementation outside features');
 }
 for(const file of files(path.join(ui,'features')).filter(f=>/\.(?:js|cjs|css)$/.test(f))){
  const rel=path.relative(ui,file).replaceAll('\\','/');
  if(!seen.has(rel))error(rel,'feature missing from UI manifest');
  const legacy=path.join(ui,path.basename(file));if(fs.existsSync(legacy))error(legacy,'duplicate legacy root implementation');
 }
 return {errors,javaFiles:javaFiles.length,uiModules:listed.filter(f=>typeof f==='string'&&f.startsWith('features/')).length};
}
module.exports={inspect};
if(require.main===module){const root=path.resolve(__dirname,'..'),result=inspect(root,path.resolve(root,'../creator-ui-prototype'));console.log(JSON.stringify(result,null,2));process.exitCode=result.errors.length?1:0;}
