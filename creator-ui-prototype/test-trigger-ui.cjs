// VM tests load the event UI explicitly after the runtime mount helpers.
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
module.exports=env=>{
  env.RFItemArea??=require('./features/triggers/item-area.cjs');
  env.RFConditionalClocks??=require('./features/triggers/conditional-clocks.cjs');
  env.structuredClone??=structuredClone;
  env.cInspector??=()=>{};
  env.cSimFields??=()=>{};
  env.cSelectedSubcard??=null;
  vm.runInContext(fs.readFileSync(path.join(__dirname,'features/triggers/canvas-item-area.js'),'utf8'),env);
  vm.runInContext(fs.readFileSync(path.join(__dirname,'features/triggers/canvas-trigger-events.js'),'utf8'),env);
};
