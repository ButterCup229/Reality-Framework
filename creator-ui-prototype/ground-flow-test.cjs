const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const b={id:'ground',ownerId:'one',form:'ground',values:{energy:999},nodes:[
  {id:'root',type:'object',kind:'item'}, {id:'timer',type:'trigger',event:'tick'},
  {id:'world',type:'effect',target:'world'}, {id:'other',type:'trigger',event:'tick'},
  {id:'player',type:'effect',target:'actor'}],edges:[{from:'root',to:'timer'},{from:'timer',to:'world'},{from:'root',to:'other'},{from:'other',to:'player'}]};
const held={id:'held',ownerId:'one',form:'held',values:{energy:8}},read=()=>8;
const env={model:{actor:'a',canvas:{boards:[held,b]}},cRead:read,cBoard:()=>b,document:{addEventListener(){}},root:{addEventListener(){}},variable:()=>({domain:'item'})};vm.createContext(env);
vm.runInContext(fs.readFileSync('features/triggers/canvas-trigger-mounts.js','utf8'),env);vm.runInContext(fs.readFileSync('features/workspace/canvas-project.js','utf8'),env);
const allowed=id=>vm.runInContext(`cGroundAutomaticAllowed(cBoard().nodes.find(n=>n.id==='${id}'))`,env);
assert.equal(allowed('timer'),true);assert.equal(allowed('other'),false,'no player output off body');assert.equal(vm.runInContext('cSelfBag("energy").energy',env),8,'ground uses same held-owned variables, not stale duplicate');
b.nodes.push({id:'pre',type:'check',conditions:[{source:'observer',right:'number'}]});b.edges.push({from:'root',to:'pre'},{from:'pre',to:'timer'});assert.equal(allowed('timer'),false,'observer guard cannot supply authoritative player');
b.nodes.at(-1).conditions=[{source:'world',right:'number'}];assert.equal(allowed('timer'),true);
b.nodes[2].target='self';assert.equal(allowed('timer'),true);
b.nodes[1].mounts={range:{enabled:true,region:{subject:'self',shape:'sphere',origin:'actor'}}};assert.equal(allowed('timer'),false,'player-centered radius is unavailable off body');
b.nodes[1].mounts.range.region.origin='self';assert.equal(allowed('timer'),true,'item-centered radius is independent');
b.nodes[1].mounts.range.region.origin='observer';b.nodes[1].mounts.range.enabled=false;assert.equal(allowed('timer'),true,'disabled range does not invent player dependency');delete b.nodes[1].mounts;
b.nodes[1].event='change';b.nodes[1].watches=[{source:'self',ref:'energy'}];assert.equal(allowed('timer'),true,'ground self change is automatic');
b.nodes[1].watches=[{source:'world',ref:'day'}];assert.equal(allowed('timer'),true,'ground world change is automatic');
b.nodes[1].watches=[{source:'actor',ref:'san'}];assert.equal(allowed('timer'),false,'ground selected watch cannot borrow holder');
b.nodes[1].watchMode='all';b.event='change';b.changedSource='actor';assert.equal(allowed('timer'),false,'wildcard actor input is not ground input');
b.changedSource='world';assert.equal(allowed('timer'),true,'wildcard world input works');
b.nodes[1].mounts={timer:{enabled:true,mode:'delay'}};assert.equal(allowed('timer'),true,'ground change delays have a self/world causal context');b.changedSource='actor';assert.equal(allowed('timer'),false,'delay never creates a missing player context');delete b.nodes[1].mounts;
b.nodes[1].event='tick';delete b.nodes[1].watches;delete b.nodes[1].watchMode;
b.nodes.push({id:'appearance',type:'object',kind:'item'});b.edges.push({from:'pre',to:'appearance'});b.nodes.find(n=>n.id==='pre').conditions=[{source:'observer',right:'number'}];assert.equal(allowed('timer'),false,'viewer-dependent appearance never chooses shared effects');
b.inheritBoardId='held';assert.equal(allowed('timer'),false,'held behavior is not inherited on the ground');
b.form='held';assert.equal(allowed('other'),true,'held player context restored');
console.log('PASS ground flow: shared own values, no borrowed player context, world/self automatic effects, viewer-only selection and held restoration');
