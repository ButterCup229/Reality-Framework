const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const graph=require('./features/workspace/canvas-engine.cjs');
const pending=[],board={id:'board',nodes:[]};
const env=vm.createContext({RFGraph:graph,document:{addEventListener(){}},cRead:{},model:{canvas:{boards:[board]}},queueMicrotask,
 cEditorRequests:{request(type,body,options){assert.equal(type,'reality-current-context');assert.equal(options.response,'reality-current-context-result');return new Promise(resolve=>pending.push(resolve));}},cCommit(fn){fn();}});
vm.runInContext(fs.readFileSync(__dirname+'/features/conditions/canvas-range.js','utf8'),env);
const flush=()=>new Promise(resolve=>setImmediate(resolve));
const make=()=>{const node={id:String(board.nodes.length),type:'range',region:vm.runInContext('cRangeDefaults()',env)};board.nodes.push(node);return node;};
const request=node=>{env.node=node;vm.runInContext('cUseCurrentRangeDimension(node)',env);};
(async()=>{
 const a=make();assert.equal(a.region.dimension,'');request(a);await flush();pending.shift()({ok:true,context:{dimension:'ad_astra:earth_orbit'}});await flush();assert.equal(a.region.dimension,'ad_astra:earth_orbit');
 request(a);await flush();assert.equal(pending.length,0,'existing dimension stays authored');
 const b=make();request(b);await flush();b.region.dimension='minecraft:the_nether';pending.shift()({ok:true,context:{dimension:'minecraft:overworld'}});await flush();assert.equal(b.region.dimension,'minecraft:the_nether','manual edit wins');
 const removed=make();request(removed);await flush();board.nodes.splice(board.nodes.indexOf(removed),1);pending.shift()({ok:true,context:{dimension:'minecraft:overworld'}});await flush();assert.equal(removed.region.dimension,'','deleted node ignored');
 const failed=make();request(failed);await flush();pending.shift()({ok:false,message:'disconnected'});await flush();assert.equal(failed.region.dimension,'','no fabricated dimension when disconnected');
 const corrected=make();request(corrected);request(corrected);await flush();assert.equal(pending.length,1);corrected.region={...corrected.region,minX:94};pending.shift()({ok:true,context:{dimension:'ad_astra:moon'}});await flush();assert.equal(corrected.region.minX,94);assert.equal(corrected.region.dimension,'ad_astra:moon');
 const r={subject:'actor',shape:'boxes',origin:'fixed',dimension:'ad_astra:earth_orbit',minX:119,minY:108,minZ:29,maxX:31,maxY:114,maxZ:31,boxes:[{minX:94,minY:108,minZ:32,maxX:92,maxY:144,maxZ:54}],boxMode:'any'};
 for(const point of [{x:94.5,y:109,z:32.5},{x:93.5,y:109,z:31.5}])assert.equal(graph.inRegion(r,{position:()=>({...point,dimension:r.dimension})}),true);
 assert.equal(graph.inRegion(r,{position:()=>({x:95,y:109,z:32.5,dimension:r.dimension})}),false);
 console.log('RANGE_DIMENSION_PASS live defaults, stale/manual guards, offline blanks, shared request and whole-cell seams');
})().catch(error=>{console.error(error);process.exitCode=1;});
