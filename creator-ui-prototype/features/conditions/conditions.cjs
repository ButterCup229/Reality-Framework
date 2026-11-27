/** Pure conditions rules, shared by Node tests and the editor. */
const RFGraphConditions=(()=>{
function regionError(r){
 if(r?.incomplete===true)return '请填写完整范围坐标／半径，空白范围不会生效';
 if(!r||!['actor','target','observer','self'].includes(r.subject)||!['box','boxes','sphere','dimension'].includes(r.shape)||!['fixed','actor','target','observer','self'].includes(r.origin)||typeof r.dimension!=='string'||!(/^([a-z0-9_.-]+:[a-z0-9_./-]+|\*)$/).test(r.dimension))return '范围对象或维度无效';
 const boxKeys=['minX','minY','minZ','maxX','maxY','maxZ'],centerKeys=['centerX','centerY','centerZ'],keys=[...boxKeys,...centerKeys,'radius'];
 const required=['box','boxes'].includes(r.shape)?boxKeys:r.shape==='sphere'?['radius',...(r.origin==='fixed'?centerKeys:[])]:[];
 if(!required.every(k=>Number.isFinite(r[k])))return '请填写完整范围坐标／半径，空白范围不会生效';
 if(keys.some(k=>r[k]!=null&&!Number.isFinite(r[k]))||r.radius!=null&&r.radius<0)return '坐标需要有限数字，半径不能为负数';
 if(r.shape==='sphere'&&r.origin==='fixed'&&r.dimension==='*')return '固定坐标的距离范围需要指定维度';
 if(r.shape==='boxes'){if(!Array.isArray(r.boxes)||!r.boxes.length||r.boxes.length>127||!['any','all','subtract'].includes(r.boxMode)||r.boxes.some(b=>!b||!boxKeys.every(k=>Number.isFinite(b[k]))))return '组合范围需要 2–128 个有效两点区域及组合方式';}else if(r.boxes!=null||r.boxMode!=null)return '多个区域请使用组合范围类型';return null;
}

function axisContains(value,a,b){
 // Integer endpoints select complete block cells. Decimal endpoints retain exact boundaries.
 const position=Number.isInteger(a)&&Number.isInteger(b)?Math.floor(value):value;
 return position>=Math.min(a,b)&&position<=Math.max(a,b);
}
function inRegion(r,read){if(regionError(r))return null;const p=read.position?.(r.subject);if(!p||p.loaded===false||!['x','y','z'].every(k=>Number.isFinite(p[k]))||typeof p.dimension!=='string')return null;if(r.dimension!=='*'&&p.dimension!==r.dimension)return false;if(r.shape==='dimension')return true;if(r.shape==='box'||r.shape==='boxes'){const inside=b=>['X','Y','Z'].every(axis=>axisContains(p[axis.toLowerCase()],b['min'+axis],b['max'+axis]));const first=inside(r);return r.shape==='box'?first:r.boxMode==='any'?first||r.boxes.some(inside):r.boxMode==='all'?first&&r.boxes.every(inside):first&&!r.boxes.some(inside);}const c=r.origin==='fixed'?{dimension:r.dimension,x:r.centerX,y:r.centerY,z:r.centerZ}:read.position?.(r.origin);if(!c||c.loaded===false||!['x','y','z'].every(k=>Number.isFinite(c[k])))return null;if(c.dimension!==p.dimension)return false;return Math.hypot(p.x-c.x,p.y-c.y,p.z-c.z)<=r.radius;}

function compare(c,read){const a=c.source==='random'&&!read.ownerProbe?read.randomSample?.(c.ref):read(c.source,c.ref),b=c.right==='number'?c.value:read(c.rightSource,c.right);if(c.op==='has')return Number.isFinite(a);if(c.op==='missing')return !Number.isFinite(a);if(!Number.isFinite(a)||!Number.isFinite(b))return false;return {'<':a<b,'<=':a<=b,'>':a>b,'>=':a>=b,'==':a===b,'!=':a!==b}[c.op]===true;}

function check(node,read){if(node._randomInternal&&node.conditions.length&&(read.ownerProbe||!read.randomSample))return null;if(node.playerId){const current=read.playerIdentity?.(node.playerIdSource||'actor'),ids=typeof current==='string'?[current]:[current?.id,current?.name],canonical=s=>String(s).replaceAll('-','').toLowerCase();if(!current)return null;if(!ids.some(id=>id&&canonical(id)===canonical(node.playerId)))return false;}return node.mode==='all'?node.conditions.every(c=>compare(c,read)):node.conditions.some(c=>compare(c,read));}
return {regionError,inRegion,compare,check};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFGraphConditions;
