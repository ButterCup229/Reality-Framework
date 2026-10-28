const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const source=fs.readFileSync(__dirname+'/features/variables/studio-database.js','utf8');
function harness(){
  const board={id:'board',primaryEntryId:'p',nodes:[{id:'p',type:'object',kind:'player'},{id:'i',type:'object',kind:'item'}],edges:[]};
  let listener,revision=7;const calls=[],notices=[],rows=[{id:'external:p',boardId:'board',entryId:'p',applied:true,enabled:false},{id:'content:i',boardId:'board',entryId:'i',applied:true,enabled:false},{id:'other',boardId:'unrelated',applied:true,enabled:true}];
  const parent={postMessage(data){calls.push(data);queueMicrotask(()=>{
    const fail=context.failId===data.change?.id&&data.change!=null;
    if(data.change&&!fail){assert.equal(data.change.revision,revision);rows.find(r=>r.id===data.change.id).enabled=data.change.enabled;revision++;}
    listener({source:parent,data:{type:'reality-database-rules-result',id:data.id,ok:!fail,message:fail?'injected failure':'ok',catalog:structuredClone({revision,rules:rows})}});
  });}};
  const context={root:{querySelector:()=>null,addEventListener(){}},window:{addEventListener(_type,callback){listener=callback;}},parent,
    RFGraph:require('./features/workspace/canvas-engine.cjs'),cBoard:()=>board,cSelected:new Set(['p']),model:{view:'canvas'},cDeliveryBusy:false,announce:s=>notices.push(s),crypto:require('node:crypto').webcrypto,setTimeout,clearTimeout};
  vm.createContext(context);context.RFEditorRequests=require('./features/workspace/editor-requests.cjs');vm.runInContext(fs.readFileSync(__dirname+'/features/workspace/canvas-bridge.js','utf8'),context);vm.runInContext(source.slice(source.indexOf('  const databaseRules='),source.indexOf('function renderVariableInspector')),context);
  return {context,board,rows,calls,notices,run:expression=>vm.runInContext(expression,context)};
}
(async()=>{
  const h=harness();await h.run('requestDatabaseRules()');
  const controls=h.run('cRuleControlContents(cBoard())');assert.equal((controls.match(/<button/g)||[]).length,1);assert.match(controls,/>开启<\/button>/);assert.doesNotMatch(controls,/当前独立规则|游戏：|读取状态|<select/);
  await h.run('cToggleBoardRules()');assert.ok(h.rows.every(r=>r.enabled));assert.deepEqual(h.calls.filter(c=>c.change).map(c=>c.change.id),['external:p','content:i']);
  h.context.cSelected=new Set(['i']);assert.match(h.run('cRuleControlContents(cBoard())'),/>关闭<\/button>/);
  await h.run('cToggleBoardRules()');assert.equal(h.rows[0].enabled,false);assert.equal(h.rows[1].enabled,false);assert.equal(h.rows[2].enabled,true);
  // Stopping a partly running board stops every applied component; selection is irrelevant.
  h.rows[0].enabled=true;await h.run('requestDatabaseRules()');await h.run('cToggleBoardRules()');assert.equal(h.rows[0].enabled,false);assert.equal(h.rows[1].enabled,false);
  h.context.failId='content:i';await h.run('cToggleBoardRules()');assert.equal(h.rows[0].enabled,true);assert.equal(h.rows[1].enabled,false);assert.ok(h.notices.some(s=>s.includes('未全部完成')));assert.match(h.run('cRuleControlContents(cBoard())'),/>关闭<\/button>/);
  h.context.failId=null;await h.run('cToggleBoardRules()');assert.equal(h.rows[0].enabled,false);assert.equal(h.rows[1].enabled,false);assert.equal(h.rows[2].enabled,true);
  // Nothing is published by a hot switch, including a board with no applied rules.
  h.board.id='new';const count=h.calls.length;await h.run('cToggleBoardRules()');assert.equal(h.calls.length,count);assert.match(h.run('cRuleControlContents(cBoard())'),/disabled/);
  assert.ok(h.calls.every(c=>c.type==='reality-database-rules'));
  console.log('BOARD_CONTROLS_PASS one board switch, selection independence, fresh revisions, mixed-state stop, failed batch recovery, no implicit publication');
})().catch(e=>{console.error(e);process.exitCode=1;});
