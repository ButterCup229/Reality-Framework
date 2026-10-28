const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const board=()=>({id:'held',form:'held',nodes:[{id:'root',type:'object',kind:'item',props:{}},{id:'use',type:'function',ability:'use_air',parentId:'root',enabled:true,params:{}},{id:'code',type:'script',permissions:{actor:{},world:{},self:{}}}],edges:[{from:'root',to:'use',port:'next',mount:true},{from:'use',to:'code',port:'next'}]});
const triggerBoard=()=>{const b=board();b.nodes[1]={id:'use',type:'trigger',event:'use_air'};delete b.edges[0].mount;return b;};
let b=board();assert.equal(G.scriptFlowError(b),null);
b.nodes[1].type='trigger';b.nodes[1].event='use_air';b.nodes[1].events=['use_air','attack'];b.nodes[1].eventMode='all';assert.equal(G.scriptFlowError(b),null);
b.nodes.push({id:'follow',type:'trigger',event:'interact'});b.edges[1].to='follow';b.edges.push({from:'follow',to:'code',port:'next'});assert.equal(G.scriptFlowError(b),null,'consecutive actual actions share controlled item transaction');
b.nodes[3].mounts={timer:{enabled:true,mode:'delay'}};assert.equal(G.scriptFlowError(b),null,'explicit held delay is supported');
for(const kind of ['block','entity']){b=triggerBoard();b.nodes[0].kind=kind;b.nodes[1].event='interact';assert.equal(G.scriptFlowError(b),null);b.nodes[1].event='tick';assert.match(G.scriptFlowError(b),/没有玩家发起者/);b.nodes[2].permissions={world:{},self:{}};assert.equal(G.scriptFlowError(b),null);b.nodes[2].permissions.target={nativeStatuses:['minecraft:glowing']};assert.match(G.scriptFlowError(b),/明确选择/);b.nodes[1].players={mode:'range'};assert.equal(G.scriptFlowError(b),null);}
b=board();b.form='ground';assert.match(G.scriptFlowError(b),/地面/);
b.nodes[2].permissions={world:{},self:{}};b.nodes[1]={id:'use',type:'trigger',event:'tick',ticks:100};delete b.edges[0].mount;assert.equal(G.scriptFlowError(b),null,'independent ground code has only world/self');
b.nodes[1].event='use_air';assert.match(G.scriptFlowError(b),/地面代码只由自动事件/);
b=board();b.nodes[2].permissions.target={};assert.match(G.scriptFlowError(b),/命中目标/);
b=board();b.nodes[1].ability='eat';assert.equal(G.scriptFlowError(b),null,'food outlet uses verified native completion');
b=triggerBoard();b.nodes[1].mounts={range:{enabled:true,mode:'inside'}};assert.equal(G.scriptFlowError(b),null);
b=triggerBoard();b.nodes[1].mounts={budget:{enabled:true}};assert.equal(G.scriptFlowError(b),null,'funded actual item action supports terminal code');
b.nodes.push({id:'second',type:'trigger',event:'attack',mounts:{budget:{enabled:true}}});b.edges[1].to='second';b.edges.push({from:'second',to:'code',port:'next'});assert.equal(G.scriptFlowError(b),null,'each consecutive actual stage may own its budget');
for(const event of ['tick','change','sustain','enter_range','leave_range']){
 b=board();b.nodes[1]={id:'use',type:'trigger',event};delete b.edges[0].mount;
 assert.equal(G.scriptFlowError(b),null,event+' uses held runtime');
}
b=triggerBoard();b.nodes[1].mounts={timer:{enabled:true,mode:'interval'}};assert.equal(G.scriptFlowError(b),null,'actual action intervals are guarded before code planning');
for(const event of ['pickup','equip','unequip','equipment_tick','block_hit','drop','place','break']){b=board();b.nodes[1]={id:'use',type:'trigger',event};delete b.edges[0].mount;assert.equal(G.scriptFlowError(b),null,event);}
b=board();b.nodes[1].ability='equipment';b.edges[1].port='block';assert.equal(G.scriptFlowError(b),null,'equipment block outlet identifies its actual input');
b=board();b.nodes[1].ability='attack';b.nodes[2].permissions.target={nativeStatuses:['minecraft:glowing']};assert.equal(G.scriptFlowError(b),null,'immediate real target permission');
b.nodes.push({id:'wait',type:'trigger',event:'attack',mounts:{timer:{enabled:true,mode:'delay'}}});b.edges[1].to='wait';b.edges.push({from:'wait',to:'code',port:'next'});assert.match(G.scriptFlowError(b),/命中目标.*延迟/,'status-only authority cannot bypass transient target restriction');
b=board();b.nodes[1].ability='potion';b.nodes[1].params={delivery:'drink'};b.nodes[2].permissions.target={};assert.equal(G.scriptFlowError(b),null,'drink function resolves its actual delivery input');
b.nodes.push({id:'wait',type:'trigger',event:'potion_drink',mounts:{timer:{enabled:true,mode:'delay',unit:'tick',ticks:5,exit:'continue'}}});b.edges[1].to='wait';b.edges.push({from:'wait',to:'code',port:'next'});assert.equal(G.scriptFlowError(b),null,'real explicit drink delay retains the actual drinker target');
for(const delivery of ['splash','lingering']){b.nodes[1].params.delivery=delivery;b.nodes[3].event=delivery==='splash'?'potion_hit':'potion_pulse';assert.equal(G.scriptFlowError(b),null,'actual thrown recipient and delayed original recipient supported');}
b.nodes[1]={id:'use',type:'trigger',event:'potion_pulse',events:['potion_pulse','tick'],eventMode:'all',ticks:100};delete b.edges[0].mount;assert.equal(G.scriptFlowError(b),null,'previously hit potion targets can continue their own automatic code lane');
for(const event of ['tick','change','enter_range','leave_range']){b.nodes[1].events=['potion_pulse',event];assert.equal(G.scriptFlowError(b),null,event+' continuation retains target authority');}
b=board();b.nodes[1]={id:'use',type:'trigger',event:'use_air',events:['use_air','tick'],eventMode:'all'};delete b.edges[0].mount;assert.equal(G.periodicCombinationError(b),null,'held periodic code uses the same capability boundary');
b=board();b.nodes[1].mounts={timer:{enabled:true,mode:'delay'}};assert.match(G.scriptFlowError(b),/必须放在触发卡/,'misplaced function timing cannot be silently discarded');
console.log('PASS physical script UI boundary: held/ground/block/entity, actual audience, potion automatic continuation, delayed entries and budgets; unavailable roles and transient item-target waits reject');
