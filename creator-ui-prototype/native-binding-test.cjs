const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const source=fs.readFileSync(require('node:path').join(__dirname,'features/content/canvas-native-binding.js'),'utf8').split('const cNativeBaseContext=')[0];
(async()=>{
  let resolve,active,notices=[];
  const first={id:'a',nativeBinding:{id:'native-a',name:'before'}},second={id:'b',nativeBinding:{id:'native-b',name:'before'}};
  active=first;
  const model={canvas:{boards:[first,second]}};
  const context=vm.createContext({model,cBoard:()=>active,root:{querySelector:()=>({checked:true})},clone:structuredClone,cCommit:fn=>fn(),announce:text=>notices.push(text),cInspector:()=>{},cEditorRequests:{request:()=>new Promise(r=>resolve=r)}});
  vm.runInContext(source,context);
  const task=vm.runInContext("cNativeRequest('read')",context);active=second;
  resolve({ok:true,receipt:{selected:true,id:'native-a',name:'after'}});await task;
  assert.equal(first.nativeBinding.name,'after');assert.equal(second.nativeBinding.name,'before','late reply cannot overwrite newly selected board');
  const deleted=vm.runInContext("cNativeRequest('read')",context);model.canvas.boards=[first];
  resolve({ok:true,receipt:{selected:true,id:'native-b',name:'after'}});await deleted;
  assert.equal(model.canvas.boards.length,1);assert.equal(second.nativeBinding.name,'before');assert.ok(notices.some(x=>x.includes('删除或改绑')));
  console.log('Native binding async ownership: 2 checks passed');
})().catch(error=>{console.error(error);process.exitCode=1;});
