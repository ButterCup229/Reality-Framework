const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const G=require('./features/workspace/canvas-engine.cjs');
const food={id:'food',type:'function',name:'食用',ability:'eat',enabled:true,parentId:'root',x:0,y:0,params:{food:4,consumeItem:false}};
const board={id:'board',name:'test',camera:{x:0,y:0,zoom:1},nodes:[{id:'root',type:'object',name:'物品',kind:'item',props:{appearance:'minecraft:dirt'},slots:[],x:0,y:0},food],edges:[{id:'mount',from:'root',to:'food',port:'next',mount:true}]};
const model={canvas:{boards:[board]}},env={model,food,cBoard:()=>board};vm.createContext(env);vm.runInContext(fs.readFileSync('features/workspace/canvas-mounts.js','utf8'),env);vm.runInContext('cInitFunctionParams(food)',env);
assert.deepEqual(food.params,{food:4,consumeItem:false,saturation:0,useTicks:32,alwaysEdible:false});
const before=JSON.stringify(model);vm.runInContext('cInitFunctionParams(food)',env);assert.equal(JSON.stringify(model),before);
G.validate(board,[]);food.params.useTicks=1.5;assert.throws(()=>G.validate(board,[]));food.params.useTicks=4;food.params.alwaysEdible='true';assert.throws(()=>G.validate(board,[]));food.params.alwaysEdible=true;G.validate(board,[]);
console.log('PASS food options: non-consuming setting retained, current defaults, idempotent initialization, integer duration and boolean validation');
