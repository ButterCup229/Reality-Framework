const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),os=require('node:os');
const {inspect}=require('./verify-feature-modules.cjs');
const root=fs.mkdtempSync(path.join(os.tmpdir(),'reality-feature-check-')),ui=path.join(root,'ui');
function put(name,text){const f=path.join(root,name);fs.mkdirSync(path.dirname(f),{recursive:true});fs.writeFileSync(f,text);}
function clean(){return inspect(root,ui).errors;}
try{
 put('ui/ui-modules.json',JSON.stringify({entry:'features/workspace/main.js',engines:[],authoring:[],sections:{},styles:[],support:[]}));
 put('ui/features/workspace/main.js','void 0;');
 const file='core/src/main/java/com/reality/core/creator/content/Example.java';
 put(file,'package com.reality.core.creator.content; public class Example {}');assert.deepEqual(clean(),[]);
 put(file,'package com.reality.core.creator; public class Example {}');assert(clean().some(e=>e.includes('creator root')));assert(clean().some(e=>e.includes('package/path')));
 put(file,'package com.reality.core.creator.content; public class Example { net.minecraft.world.X world; }');assert(clean().some(e=>e.includes('platform dependency')));
 put(file,'package com.reality.core.creator.content; public class Example { Object x=ItemBlueprintStore.JSON; }');assert(clean().some(e=>e.includes('CreatorJson')));
 put(file,'package com.reality.core.creator.content; public class Example {}');
 const asset='common/src/main/java/com/reality/common/creator/assets/AssetExample.java';
 put(asset,'package com.reality.common.creator.assets; public class AssetExample {}');assert.deepEqual(clean(),[]);
 for(const dependency of ['authoring.ExternalAssetCompiler','content.ItemBlueprintStore','editor.ExternalEditorStore']){
  put(asset,`package com.reality.common.creator.assets; public class AssetExample { com.reality.common.creator.${dependency} value; }`);
  assert(clean().some(e=>e.includes('shared contract depends')));
 }
 put(asset,'package com.reality.common.creator.assets; public class AssetExample {}');
 const nested='common/src/main/java/com/reality/common/creator/assets/codec/CodecExample.java';
 put(nested,'package com.reality.common.creator.assets.codec; public class CodecExample { com.reality.common.creator.authoring.ExternalAssetCompiler value; }');
 assert(clean().some(e=>e.includes('shared contract depends')));
 fs.unlinkSync(path.join(root,nested));assert.deepEqual(clean(),[]);
 put('ui/features/workspace/unlisted.js','void 0;');assert(clean().some(e=>e.includes('missing from UI manifest')));
 fs.unlinkSync(path.join(ui,'features/workspace/unlisted.js'));
 put('ui/main.js','void 0;');assert(clean().some(e=>e.includes('duplicate legacy')));fs.unlinkSync(path.join(ui,'main.js'));
 fs.unlinkSync(path.join(ui,'features/workspace/main.js'));assert(clean().some(e=>e.includes('missing UI module')));
 console.log('Feature boundary checker: valid fixtures and 11 regression guards passed');
}finally{fs.rmSync(root,{recursive:true,force:true});}
