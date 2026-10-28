const assert = require('node:assert/strict');
const {test} = require('node:test');
const library = require('./features/content/library-model.cjs');
const clone = value => structuredClone(value);
const uid = (() => {let next = 0; return () => 'new-' + ++next;})();
test('separating old mixed folders preserves scene identity and is idempotent',()=>{
  const m=fixture();m.buildingScenes=[{id:'structure',name:'建筑',phases:[{id:'saved-phase'}]}];
  m.canvas.folderAssignments['building:structure']='folder';const scene=clone(m.buildingScenes);
  library.separateBuildings(m,uid);const target=m.canvas.folderAssignments['building:structure'];
  assert.notEqual(target,'folder');assert.equal(m.canvas.folderAssignments['object:item'],'folder');
  assert.equal(m.canvas.folders.find(f=>f.id===target).section,'building-library');
  assert.deepEqual(m.buildingScenes,scene);const once=clone(m);library.separateBuildings(m,uid);assert.deepEqual(m,once);
});
test('buildings use their own folders, rename and delete without touching objects',()=>{
  const m=fixture();m.buildingScenes=[{id:'structure',name:'建筑'}];const key='building:structure';
  assert.equal(library.entry(m,key).kind,'building');assert.throws(()=>library.move(m,key,'folder'),/分区/);library.folder(m,'create',{newId:'building-folder',name:'素材',section:'building-library'});library.move(m,key,'building-folder');library.rename(m,key,'新建筑');assert.equal(m.buildingScenes[0].name,'新建筑');
  library.folder(m,'delete',{id:'building-folder'});assert.equal(m.canvas.folderAssignments[key],undefined);assert.equal(m.canvas.folderAssignments['object:item'],'folder');assert.equal(m.buildingScenes.length,1);
  const objects=clone(m.objects);library.remove(m,key);assert.equal(m.buildingScenes.length,0);assert.deepEqual(m.objects,objects);assert.equal(m.view,'building-library');
});

function fixture() {
  return {
    objects: [{id:'item', name:'石果', kind:'item'}, {id:'entity', name:'旅人', kind:'entity'}],
    variables: [{id:'player.san', domain:'player'}], assets: [{id:'texture', data:'shared'}],
    objectId:'item', sourceItemId:'item', sourceStateId:'old', view:'canvas',
    rules:[{id:'daily', name:'每日', conditions:[]}], playerEffects:[],
    ruleId:'daily', playerEffectId:null, libraryFolder:'folder',
    canvas: {version:1, boardId:'held', folders:[{id:'folder', name:'素材'}],
      folderAssignments:{'object:item':'folder', 'object:entity':'folder', 'board:daily-board':'folder'},
      boards:[
        {id:'held', ownerId:'item', form:'held', kind:'item', name:'石果 · 背包 / 手持', values:{}, nodes:[
          {id:'root', type:'object', name:'石果', groupId:'root', props:{textureAsset:'texture'}},
          {id:'place', type:'function', parentId:'root', routeChoice:'block'},
          {id:'block', type:'object', name:'放置后的方块', groupId:'block', phaseStart:true},
          {id:'trigger', type:'trigger', mounts:{budget:{id:'reality:old_timer', enabled:true, value:{initial:0}}}},
          {id:'check', type:'check', conditions:[{ref:'timer:reality:old_timer', right:'timer:reality:old_timer'}]},
          {id:'script', type:'script', name:'timer:reality:old_timer', source:'// timer:reality:old_timer', published:'actor.add("player.san", 1);'}
        ], edges:[{id:'edge1', from:'root', to:'place', mount:true}, {id:'edge2', from:'place', to:'block'}],
        placedRootId:'block', timerElapsed:400, worldDayTime:800, triggerRuntime:{pending:true}, timerRuns:{used:true},
        combatPreview:{health:{a:5}}, objectPeriodicSimulationTick:100, worldPreview:{weather:'rain'}},
        {id:'ground', ownerId:'item', form:'ground', kind:'item', name:'石果 · 丢在地上', inheritBoardId:'held', sourceBoardId:'held', nodes:[], edges:[]},
        {id:'entity-board', ownerId:'entity', form:'base', kind:'entity', name:'旅人 · 本体', nodes:[], edges:[]},
        {id:'daily-board', kind:'world', name:'全局 · 每日', sourceRuleId:'daily', nodes:[{id:'world', type:'object', name:'每日'}], edges:[]}
      ]}
  };
}

test('reading the library is pure and hides placement archives', () => {
  const model=fixture();model.objects.push({id:'archive', placementOnly:true});
  model.canvas.boards.push({id:'archive-board', inlineArchive:true, nodes:[]});
  const before=clone(model);assert.equal(library.entries(model).length,3);assert.deepEqual(model,before);
});

test('delete one owner removes all its forms, not other contents or shared data', () => {
  const model=fixture(), before=clone(model);
  const plan=library.remove(model,'object:item');assert.deepEqual(plan.boardIds,['held','ground']);
  assert.equal(model.canvas.boards.length,2);assert.equal(model.view,'library');
  assert.equal(model.objectId,'entity');assert.equal(model.sourceItemId,null);
  assert.equal(model.canvas.folderAssignments['object:item'],undefined);
  assert.deepEqual(model.assets,before.assets);assert.deepEqual(model.variables,before.variables);
  assert.deepEqual(model.canvas.boards[0],before.canvas.boards[2]);assert.deepEqual(model.rules,before.rules);
});

test('external dependencies block delete without partially removing anything', () => {
  for(const reference of [{inheritBoardId:'held'}, {sourceBoardId:'ground'}, {nodes:[{links:[{boardId:'held'}]}]}]) {
    const model=fixture();Object.assign(model.canvas.boards[2],reference);
    const before=clone(model);assert.throws(()=>library.remove(model,'object:item'),/仍被/);assert.deepEqual(model,before);
  }
});

test('delete the last content leaves a valid empty selection and no legacy rule to revive', () => {
  const model=fixture();for(const row of library.entries(model))library.remove(model,row.key);
  assert.deepEqual(model.objects,[]);assert.deepEqual(model.canvas.boards,[]);assert.deepEqual(model.rules,[]);
  assert.equal(model.canvas.boardId,null);assert.equal(model.objectId,null);assert.equal(model.ruleId,null);
  assert.deepEqual(model.canvas.folderAssignments,{});assert.equal(model.canvas.folders.length,1);
});

test('folder deletion preserves all contents and moves them to unfiled', () => {
  const model=fixture(), before=clone(model);
  library.folder(model,'delete',{id:'folder'});
  assert.deepEqual(model.objects,before.objects);assert.deepEqual(model.canvas.boards,before.canvas.boards);
  assert.deepEqual(model.canvas.folderAssignments,{});assert.equal(model.libraryFolder,'');
});

test('folder names, moves and stale entries are checked', () => {
  const model=fixture();assert.throws(()=>library.folder(model,'create',{newId:'another',name:'素材'}),/同名/);
  assert.throws(()=>library.move(model,'object:item','missing'),/不存在/);
  assert.throws(()=>library.rename(model,'missing','名称'),/不存在/);
  assert.throws(()=>library.rename(model,'object:item',' '),/1–80/);
  library.folder(model,'create',{newId:'new-folder',name:'新文件夹'});library.move(model,'object:item','new-folder');
  assert.equal(model.canvas.folderAssignments['object:item'],'new-folder');
  library.folder(model,'rename',{id:'new-folder',name:'改名'});assert.equal(model.canvas.folders[1].name,'改名');
  library.move(model,'object:item','');assert.equal(model.canvas.folderAssignments['object:item'],undefined);
});

test('rename keeps identity and synchronizes both forms, not custom phase names', () => {
  const model=fixture();library.rename(model,'object:item','新名称');
  assert.equal(model.objects[0].id,'item');assert.equal(model.canvas.boards[0].nodes[0].name,'新名称');
  assert.equal(model.canvas.boards[0].nodes[2].name,'放置后的方块');
  assert.equal(model.canvas.boards[1].name,'新名称 · 丢在地上');
  library.rename(model,'board:daily-board','天象');assert.equal(model.rules[0].name,'天象');
  assert.equal(model.canvas.boards[3].nodes[0].name,'天象');
});

test('duplicate remaps identities, placements, mounts, timers and held-ground links together', () => {
  const model=fixture(), before=clone(model), result=library.duplicate(model,'object:item',uid);
  const copies=library.boardsFor(model,result.key), held=copies.find(b=>b.form==='held'), ground=copies.find(b=>b.form==='ground');
  assert.equal(copies.length,2);assert.notEqual(held.ownerId,'item');assert.equal(ground.inheritBoardId,held.id);assert.equal(ground.sourceBoardId,held.id);
  assert.equal(held.nodes[0].name,result.name);assert.equal(held.nodes[0].groupId,held.nodes[0].id);
  assert.equal(held.nodes[1].parentId,held.nodes[0].id);assert.equal(held.nodes[1].routeChoice,held.nodes[2].id);
  assert.equal(held.edges[0].from,held.nodes[0].id);assert.equal(held.edges[0].to,held.nodes[1].id);assert.equal(held.edges[0].mount,true);
  const timer='timer:'+held.nodes[3].mounts.budget.id;assert.notEqual(timer,'timer:reality:old_timer');
  assert.equal(held.nodes[4].conditions[0].ref,timer);assert.equal(held.nodes[4].conditions[0].right,timer);
  assert.equal(held.nodes[5].name,'timer:reality:old_timer');assert.equal(held.nodes[5].source,'// timer:reality:old_timer');
  for(const field of ['placedRootId','timerElapsed','worldDayTime','triggerRuntime','timerRuns','combatPreview','objectPeriodicSimulationTick','worldPreview'])assert.equal(held[field],undefined,field);
  assert.equal(model.canvas.folderAssignments[result.key],'folder');assert.equal(held.nodes[0].props.textureAsset,'texture');
  assert.deepEqual(model.canvas.boards.slice(0,4),before.canvas.boards);assert.deepEqual(model.objects.slice(0,2),before.objects);
  held.nodes[0].props.textureAsset='edited-copy';assert.deepEqual(model.canvas.boards[0],before.canvas.boards[0]);
});

test('an independent ground branch remaps timer references from the copied held flow', () => {
  const model=fixture();delete model.canvas.boards[1].inheritBoardId;
  model.canvas.boards[1].nodes=[{id:'ground-check',type:'check',conditions:[{ref:'timer:reality:old_timer'}]}];
  const result=library.duplicate(model,'object:item',uid), [held,ground]=library.boardsFor(model,result.key);
  assert.equal(ground.nodes[0].conditions[0].ref,'timer:'+held.nodes[3].mounts.budget.id);
});

test('duplicate global rules separates their legacy identity too', () => {
  const model=fixture(), result=library.duplicate(model,'board:daily-board',uid), [board]=library.boardsFor(model,result.key);
  assert.notEqual(board.sourceRuleId,'daily');assert.equal(model.rules.length,2);assert.equal(board.nodes[0].name,result.name);
  library.remove(model,result.key);assert.equal(model.rules.length,1);assert.equal(model.rules[0].id,'daily');
});

test('duplicate names stay unique and within the name limit', () => {
  const model=fixture();library.rename(model,'object:item','长'.repeat(80));
  const one=library.duplicate(model,'object:item',uid), two=library.duplicate(model,'object:item',uid);
  assert.ok(one.name.length<=80);assert.ok(two.name.length<=80);assert.notEqual(one.name,two.name);
});
