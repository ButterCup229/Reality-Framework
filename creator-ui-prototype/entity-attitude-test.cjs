const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),G=require('./features/workspace/canvas-engine.cjs');
const owner={id:'o',type:'object',kind:'entity',name:'生物',entry:true,x:0,y:0,props:{appearance:'minecraft:pig'},slots:[]};
const attitude={id:'a',type:'function',ability:'attitude',name:'态度',parentId:'o',enabled:true,x:0,y:0,params:{attitude:'hostile'}};
const board={id:'b',name:'生物',camera:{x:0,y:0,zoom:1},nodes:[owner,attitude],edges:[{id:'e',from:'o',to:'a',port:'next',mount:true}]};
assert.equal(G.validate(board,[]),true);assert.ok(G.edgeError(board,'a','o'));
let id=0;const pasted=G.paste(board,G.copy(board,['o']),()=>`new${++id}`,[]);const copy=pasted.nodes.find(n=>n.ability==='attitude');assert.equal(copy.params.attitude,'hostile');copy.params.attitude='ignore';assert.equal(attitude.params.attitude,'hostile');
const invalid=structuredClone(board);invalid.nodes[1].params.attitude='invalid';assert.throws(()=>G.validate(invalid,[]));
const env={document:{addEventListener(){}},root:{addEventListener(){}},model:{actor:'a'},cBoard:()=>board,cMountChildren:id=>board.nodes.filter(n=>n.parentId===id),cTimeFieldVisible:()=>true,RFGraph:G};vm.createContext(env);vm.runInContext(fs.readFileSync('features/workspace/canvas-mounts.js','utf8'),env);
env.owner=owner;env.attitude=attitude;assert.equal(vm.runInContext('cIsPassive(attitude)',env),true);assert.equal(vm.runInContext('cResolvedObject(owner).props.attitude',env),'hostile');assert.match(vm.runInContext('cFunctionSummary(attitude)',env),/敌对/);
for(const mode of ['neutral','friendly','default','ignore']){const b=structuredClone(board);b.nodes[1].params.attitude=mode;assert.equal(G.validate(b,[]),true);}
assert.deepEqual(JSON.parse(vm.runInContext("JSON.stringify(cFunctionChoices(attitude,'attitude').map(x=>x[0]))",env)),['hostile','neutral','friendly']);
attitude.enabled=false;assert.equal(vm.runInContext('cResolvedObject(owner).props.attitude',env),undefined);
env.cAbilities={attitude:'态度',physics:'碰撞',eat:'食用',world_time:'世界时间'};
assert.deepEqual(JSON.parse(vm.runInContext('JSON.stringify(cFunctionAbilityOptions(attitude).map(x=>x[0]))',env)),['attitude','physics']);
attitude.ability='eat';assert.match(vm.runInContext('cFunctionAbilityOptions(attitude).find(x=>x[0]==="eat")[1]',env),/不适用/);
console.log('PASS entity attitude component: passive mounted ownership, copy isolation, preview and invalid values');
