const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const defs=[{id:'inventoryqa:mode',domain:'player'}];
const effect=(id,profile)=>({id,name:id,type:'effect',effect:'inventory',target:'actor',inventoryProfile:profile,value:0,text:'',enabled:true,color:'#ffffff',x:200,y:0});
const board=()=>({id:'inventoryqa',name:'背包测试',enabled:true,values:{},camera:{x:0,y:0,zoom:1},nodes:[
 {id:'root',name:'玩家',type:'object',kind:'player',props:{},values:{},slots:[],x:0,y:0},
 {id:'gate',name:'条件',type:'check',priority:10,mode:'all',conditions:[{source:'actor',ref:'inventoryqa:mode',op:'>',right:'number',value:2}],x:100,y:0},
 effect('a','qa:a'),effect('b','qa:b')],edges:[{id:'start',from:'root',to:'gate',port:'next'},{id:'yes',from:'gate',to:'b',port:'yes'},{id:'no',from:'gate',to:'a',port:'no'}]});
const read=value=>Object.assign(()=>value,{position:()=>({x:0,y:64,z:0,dimension:'minecraft:overworld'})});
let b=board(),saved=structuredClone(b);G.validate(b,defs);assert.equal(G.playerInventoryError(b),null);assert.equal(G.triggerChainIssues(b).length,0);
assert.equal(G.evaluate(b,read(3)).inventoryProfile,'qa:b');assert.equal(G.evaluate(b,read(1)).inventoryProfile,'qa:a');assert.equal(G.evaluate(b,read(undefined)).inventoryProfile,'qa:a');assert.deepEqual(b,saved);
b.nodes.push(effect('clash','qa:clash'));b.edges.push({id:'clash',from:'gate',to:'clash',port:'yes'});assert.ok(G.evaluate(b,read(3)).inventoryConflict);assert.ok(G.conflicts(b).some(i=>i.kind==='error'));
b.nodes.at(-1).inventoryProfile='qa:b';assert.ok(!G.evaluate(b,read(3)).inventoryConflict);
b.nodes.at(-1).inventoryDeath={mode:'keep',scope:'all',profiles:[],slots:[],respectKeepInventory:true};assert.ok(G.evaluate(b,read(3)).inventoryConflict,'same bank with different death rules conflicts');
b=board();b.nodes[2].inventoryDeath={mode:'selected',scope:'list',profiles:['qa:a'],slots:[0,36,40],respectKeepInventory:false};G.validate(b,defs);
b.nodes[2].inventoryDeath.slots.push(41);assert.match(G.playerInventoryError(b),/死亡/);
b=board();b.nodes[2].inventoryProfile='';b.nodes[2].inventoryDeath={mode:'selected',scope:'list',profiles:[],slots:[],respectKeepInventory:true};assert.doesNotThrow(()=>G.validate(b,defs),'unfinished fields may be saved as a draft');assert.ok(G.playerInventoryError(b),'unfinished fields cannot publish');
b.nodes[2].inventoryDeath.profiles=null;assert.throws(()=>G.validate(b,defs),/死亡/,'malformed arrays cannot enter the inspector');assert.doesNotThrow(()=>G.conflicts(b),'conflict diagnostics do not crash on rejected input');
b=board();b.nodes[1].conditions[0].source='observer';assert.match(G.playerInventoryError(b),/该玩家/);
b=board();b.nodes[2].effect='add';assert.match(G.playerInventoryError(b),/独立流程/);
b=board();b.nodes[1]={id:'gate',name:'维度',type:'range',priority:20,region:{subject:'actor',shape:'dimension',origin:'fixed',dimension:'minecraft:the_nether',minX:0,minY:0,minZ:0,maxX:0,maxY:0,maxZ:0,centerX:0,centerY:0,centerZ:0,radius:0},x:100,y:0};assert.equal(G.evaluate(b,read(3)).inventoryProfile,'qa:a');
console.log('PASS inventory policy: current/missing values, dimensions, conflict/death policy, exact slots, pure preview, scope validation');
