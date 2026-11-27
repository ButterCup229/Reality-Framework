const assert=require('node:assert/strict'),A=require('./features/assets/appearance-model.cjs');
let sequence=0;const uid=()=>String(++sequence);
function fixture(){return {canvas:{boards:[{nodes:[{id:'o',type:'object',kind:'item',props:{}},{id:'m',type:'function',ability:'model',parentId:'o',params:{inventory:'mesh',held:'',rotationX:30}},{id:'t',type:'function',ability:'texture',parentId:'o',params:{inventory:'skin',ground:''}}],edges:[{id:'em',from:'o',to:'m',port:'next',mount:true},{id:'et',from:'o',to:'t',port:'next',mount:true}]}]}};}
const p=fixture();A.migrate(p,uid);let b=p.canvas.boards[0];assert.equal(b.nodes.length,2);assert.equal(b.edges.length,1);assert.equal(b.nodes[1].id,'m');assert.equal(b.nodes[1].ability,'appearance');assert.deepEqual(b.nodes[1].params,{modelInventory:'mesh',modelHeld:'',modelGround:'$inherit',rotationX:30,textureInventory:'skin',textureHeld:'$inherit',textureGround:''});
const once=structuredClone(p);A.migrate(p,uid);assert.deepEqual(p,once);
for(const corrupt of [x=>x.canvas.boards[0].edges.push({from:'t',to:'o',port:'next'}),x=>x.canvas.boards[0].edges[0].mount=false]){let q=fixture();corrupt(q);const before=structuredClone(q);A.migrate(q,uid);assert.deepEqual(q,before);}
const props={canvas:{boards:[{nodes:[{id:'o',type:'object',kind:'block',props:{modelAsset:'mesh',textureAsset:'skin',visualScale:2}}],edges:[]}]}};A.migrate(props,uid);assert.equal(props.canvas.boards[0].nodes[1].params.modelInventory,'mesh');assert.equal(props.canvas.boards[0].nodes[0].props.visualScale,2);
const transfer=require('./features/content/studio-transfer.cjs');assert.ok(transfer);
console.log('appearance migration: legacy pairs, explicit empty, inheritance, identity, idempotence, invalid mounts and legacy props passed');
