const assert=require('node:assert/strict'),fs=require('node:fs'),{chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
(async()=>{const b=await chromium.launch({headless:true,channel:'msedge'});try{
 const p=await b.newPage();await p.setContent('<html></html>');await p.addScriptTag({content:fs.readFileSync('features/scripts/script-engine.cjs','utf8')});
 const result=await p.evaluate(async()=>{
  const defs=[{id:'player.sanity',domain:'player'}],values={target:{'player.sanity':30}},permissions={target:{read:['player.sanity'],write:['player.sanity'],nativeStatuses:['minecraft:strength'],buffs:['reality:focus']}};
  const source='const delta = [1,2,3].reduce((a,b)=>a+b,0); function apply(v) { target.add("player.sanity", -v); } for (let i=0;i<2;i++) apply(delta);';
  const actions=await RFScript.execute(source,values,defs,false,permissions),errors=[];
  for(const s of ['while(true) {}','target.add("world.wrong", 1);','target.add("player.sanity", Infinity);','document.body.remove();','return fetch("https://example.com");'])try{await RFScript.execute(s,values,defs,false,permissions);}catch(e){errors.push(e.message);}
  await RFScript.execute('const f = () => 2;',{},defs,true);
  const authorization=[];
  for(const [code,access,bag] of [
   ['target.get("player.sanity");',{},values],
   ['target.has("player.sanity");',{target:{write:['player.sanity']}},values],
   ['target.add("player.sanity",1);',{target:{read:['player.sanity']}},values],
   ['target.add("player.sanity",1);',permissions,{}],
   ['target.status("minecraft:speed");',permissions,values],
   ['target.buff("reality:other","player.sanity",1);',permissions,values]
  ])try{await RFScript.execute(code,bag,defs,false,access);}catch(e){authorization.push(e.message);}
  const writeOnly=await RFScript.execute('target.add("player.sanity",2);',values,defs,false,{target:{write:['player.sanity']}});
  const statuses=await RFScript.execute('target.status("minecraft:strength");target.buff("reality:focus","player.sanity",2);',values,defs,false,permissions);
  return {actions,errors,authorization,writeOnly,statuses,frames:document.querySelectorAll('iframe').length};
 });
 assert.deepEqual(result.actions.map(a=>a.value),[-6,-6]);assert.equal(result.errors.length,5);assert.match(result.errors[0],/超时/);assert.equal(result.authorization.length,6);assert.equal(result.writeOnly[0].value,2);assert.equal(result.statuses.length,2);assert.equal(result.frames,0);
 console.log('PASS standard JS, timeout, no DOM/network, explicit independent read/write, missing binding/status rejection, cleanup');
}finally{await b.close();}})().catch(e=>{console.error(e);process.exitCode=1;});
