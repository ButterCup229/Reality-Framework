const assert=require('node:assert/strict'),G=require('./features/workspace/canvas-engine.cjs');
const board={id:'container-test',name:'容器',camera:{x:0,y:0,zoom:1},nodes:[
 {id:'root',name:'方块',type:'object',kind:'block',props:{appearance:'minecraft:chest'},slots:[],x:0,y:0},
 {id:'contents',name:'容器',type:'function',ability:'container',parentId:'root',enabled:true,params:{container:true},slots:[{slot:0,item:'minecraft:diamond',count:3}],x:0,y:50}
],edges:[{id:'mount',from:'root',to:'contents',port:'next',mount:true}]};
G.validate(board,[]);const slots=board.nodes[1].slots;slots.push({...slots[0]});assert.throws(()=>G.validate(board,[]),/容器格号/);slots.pop();
for(const change of [{slot:27},{slot:-1},{count:0},{count:1.5},{item:'minecraft:air'},{item:'not an id'}]){
 const before={...slots[0]};Object.assign(slots[0],change);assert.throws(()=>G.validate(board,[]),/容器格号/);slots[0]=before;
}
board.nodes[1].enabled=false;slots[0].count=NaN;assert.throws(()=>G.validate(board,[]),/容器格号/);
console.log('PASS container seeds: unique slots, integer counts, IDs and disabled validation');
// Identical seeds are not interchangeable historical inventories. Parallel branches must choose
// a priority instead of arbitrarily opening one of two different persisted containers.
const obj=id=>({id,type:'object',kind:'block',props:{appearance:'minecraft:chest'},slots:[]});
const container=(id,parentId)=>({id,type:'function',ability:'container',parentId,enabled:true,params:{container:true},slots:[]});
const parallel={nodes:[obj('root'),{id:'check',type:'check',mode:'all',priority:10,conditions:[]},obj('a'),obj('b'),container('ia','a'),container('ib','b')],edges:[{from:'root',to:'check',port:'next'},{from:'check',to:'a',port:'yes'},{from:'check',to:'b',port:'yes'},{from:'a',to:'ia',port:'next',mount:true},{from:'b',to:'ib',port:'next',mount:true}]};
const preview=G.evaluate(parallel,()=>0);assert.equal(preview.objects.length,0);assert.ok(preview.blocked.some(b=>b.key.startsWith('object:')));
console.log('PASS independent inventory branches conflict even when seeds look identical');
