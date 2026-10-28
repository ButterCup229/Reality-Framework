// Project simulation now commits trigger credits transactionally. VM harnesses must load
// the same runtime extension as the browser, rather than silently rolling back on a missing hook.
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
module.exports=env=>{
  env.RFTriggerQuota=require('./features/triggers/trigger-quota-engine.cjs');
  vm.runInContext(fs.readFileSync(path.join(__dirname,'features/triggers/canvas-trigger-quota.js'),'utf8'),env);
};
