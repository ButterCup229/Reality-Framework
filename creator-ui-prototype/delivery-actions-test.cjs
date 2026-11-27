const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const code=fs.readFileSync(__dirname+'/features/content/canvas-delivery.js','utf8');
function harness(kind='item'){
  let click,message;const sent=[],notices=[],dialogs=[],rows=new Map(),board={id:'stable-board',form:'held',nodes:[{id:'root',type:'object',kind}],edges:[]};
  const parent={postMessage(data){sent.push(data);const ok=data.entryId!==context.failEntry;if(ok&&data.type==='reality-publish-content'){if(data.operation==='withdraw')rows.delete(data.entryId);else rows.set(data.entryId,{entryId:data.entryId,applied:true});context.applied=rows.size>0;}queueMicrotask(()=>message({source:parent,data:{type:'reality-give-result',id:data.id,ok,message:ok?'完成':'injected failure'}}));}};
  const context={window:{addEventListener(type,handler){message=handler;}},document:{addEventListener(type,handler){click=handler;}},
    parent,root:{contains:()=>true,querySelector:()=>null},MutationObserver:class{observe(){}},
    RFGraph:require('./features/workspace/canvas-engine.cjs'),databaseRules:{pending:null},cRulePart:b=>b,applied:false,cApplied:()=>context.applied,cApplicationRow:(_b,id='root')=>rows.get(id),cBoardApplicationRows:()=>[...rows.values()],esc:s=>s,cBoard:()=>board,persist:async()=>true,loadBlocked:false,cMigrationError:null,cWorkspaceMode:'edit',
    announce:message=>notices.push(message),cLibraryDialog:dialog=>dialogs.push(dialog),cSyncRuleControl:()=>{},requestDatabaseRules:()=>{},$:()=>({innerHTML:''}),crypto:require('node:crypto').webcrypto,setTimeout,clearTimeout};
  vm.createContext(context);context.RFEditorRequests=require('./features/workspace/editor-requests.cjs');vm.runInContext(fs.readFileSync(__dirname+'/features/workspace/canvas-bridge.js','utf8'),context);vm.runInContext(fs.readFileSync(__dirname+'/features/content/canvas-game-coverage.js','utf8'),context);vm.runInContext(code,context);
  return {board,sent,notices,dialogs,context,rows,async click(attribute){const button={disabled:false,hasAttribute:attr=>attr===attribute};await click({target:{closest:()=>button},stopImmediatePropagation(){}});assert.equal(button.disabled,false);}};
}
(async()=>{
  const h=harness();await h.click('data-c-publish');await h.click('data-c-deliver');
  const coverage=vm.runInContext('cGameCoverage()',h.context);
  for(const phrase of [/全局普通单事件和显式组合的等待都保存到世界私有数据/,/回服后按原到期时间处理/,/普通单事件无需改成组合/,/同一轮定时检查汇总的多名玩家，其相同世界输出合并一次/,/不同真实动作入口不强行合并/,/物理动作间隔门控/,/不是动作后冷却/,/旧全局普通动作间隔门控仍保留/,/地面单周期和进入／离开范围可新建延迟/,/独立地面周期组合/,/不足时不记这次点击/,/旧版先点后等记录只保留诊断，不重放/])assert.match(coverage,phrase);
  assert.doesNotMatch(coverage,/仅在当前服务器会话内有效|同游戏 tick 多名玩家产生的相同世界输出合并一次|地面组合与新建延迟尚不支持/);
  assert.match(coverage,/手持物品／方块／生物／全局规则/);assert.match(coverage,/余额和步骤保存在世界私有数据/);assert.doesNotMatch(coverage,/物品入口、HUD 与显式延迟的储量引用尚未接通|物品外观引用及储量同时挂显式延迟尚未接通/);
  assert.match(coverage,/物品储量外观/);assert.match(coverage,/不发送私人余额与动作进度/);assert.match(coverage,/方块／生物储量延迟/);assert.match(coverage,/全局储量延迟/);assert.match(coverage,/手持储量延迟/);assert.match(coverage,/到期不再次扣款/);
  for(const phrase of [/计时储量展示/,/默认关闭/,/我的状态 → 计时储量/,/个人只看自己的余额/,/只读当前值/,/也没固定储量时不查询/])assert.match(coverage,phrase);
  assert.doesNotMatch(coverage,/储量 HUD、储量同时挂显式延迟仍未接通/);
  assert.deepEqual(h.sent.map(p=>p.type),['reality-publish-content','reality-give-content']);
  assert.deepEqual(h.dialogs.map(d=>d.title),['操作完成','操作完成']);
  assert.ok(h.sent.every(p=>p.boardId==='stable-board'));assert.notEqual(h.sent[0].id,h.sent[1].id);assert.deepEqual(h.sent.map(p=>p.operation),['apply','give']);await h.click('data-c-reload');h.context.persist=async()=>false;await h.click('data-c-publish');assert.deepEqual(h.sent.map(p=>p.operation),['apply','give','reload','withdraw']);assert.equal(h.context.applied,false,'withdraw does not depend on saving invalid draft');
  for(const kind of ['world','player']){const r=harness(kind);await r.click('data-c-publish');await r.click('data-c-deliver');assert.equal(r.sent.length,1);assert.ok(r.sent.every(p=>p.type==='reality-publish-content'));}
  const ground=harness();ground.board.form='ground';await ground.click('data-c-publish');assert.equal(ground.sent.length,0);
  const failed=harness();failed.context.persist=async()=>false;await failed.click('data-c-publish');assert.equal(failed.sent.length,0);assert.ok(failed.notices.some(n=>n.includes('未发送')));
  const blocked=harness();blocked.context.loadBlocked=true;await blocked.click('data-c-deliver');assert.equal(blocked.sent.length,0);
  const testing=harness();testing.context.cWorkspaceMode='test';await testing.click('data-c-publish');await testing.click('data-c-deliver');assert.equal(testing.sent.length,0,'simulation workspace never sends a publication or give request');assert.ok(testing.notices.every(n=>n.includes('草稿模拟区不执行发布或生成')));
  testing.context.cWorkspaceMode='edit';await testing.click('data-c-publish');assert.equal(testing.sent.length,1,'returning to authoring restores explicit publication');
  const timedFunction=harness();timedFunction.board.nodes.push({id:'eat',type:'function',ability:'eat',enabled:true},{id:'trigger',type:'trigger',event:'eat',mounts:{window:{enabled:true,startTick:0,endTick:12000}}});timedFunction.board.edges.push({from:'root',to:'eat',port:'next'},{from:'eat',to:'trigger',port:'next'});const draft=JSON.stringify(timedFunction.board);await timedFunction.click('data-c-publish');await timedFunction.click('data-c-deliver');assert.deepEqual(timedFunction.sent.map(p=>p.type),['reality-publish-content','reality-give-content']);assert.equal(JSON.stringify(timedFunction.board),draft,'supported function-exit time windows publish without rewriting the draft');
  for(const kind of ['entity','item']){const instance=harness(kind);instance.context.cInstanceSession={kind,editable:true};await instance.click('data-c-publish');await instance.click('data-c-deliver');assert.equal(instance.sent.length,0);assert.ok(instance.notices.every(n=>n.includes('单实例工作副本')));}
  const batch=harness('player');batch.board.nodes.push({id:'second',type:'object',kind:'item'});batch.context.failEntry='second';
  await batch.click('data-c-publish');assert.equal(batch.rows.size,1);assert.equal(batch.dialogs.at(-1).title,'操作未完成');assert.match(batch.dialogs.at(-1).message,/1\/2/);
  batch.context.failEntry=null;await batch.click('data-c-reload');assert.deepEqual(batch.sent.slice(-2).map(p=>[p.entryId,p.operation]),[['root','reload'],['second','apply']]);assert.equal(batch.rows.size,2);
  await batch.click('data-c-publish');assert.deepEqual(batch.sent.slice(-2).map(p=>[p.entryId,p.operation]),[['root','withdraw'],['second','withdraw']]);assert.equal(batch.rows.size,0);
  const invalid=harness();invalid.board.nodes.push({id:'stray',type:'effect',effect:'heal'});await invalid.click('data-c-publish');assert.equal(invalid.sent.length,0,'check all disconnected components before publishing any');
  const items=harness();items.board.nodes.push({id:'second',type:'object',kind:'item'}, {id:'later',type:'object',kind:'item',entry:false});items.board.edges.push({from:'root',to:'later',port:'next'});
  await items.click('data-c-publish');items.context.persist=async()=>{throw Error('give must not save or apply a draft');};
  await items.click('data-c-deliver');assert.deepEqual(items.sent.filter(p=>p.type==='reality-give-content').map(p=>p.entryId),['root','second'],'all independent entries, never a later form');assert.match(items.dialogs.at(-1).message,/2 件/);
  items.rows.delete('second');let count=items.sent.length;await items.click('data-c-deliver');assert.equal(items.sent.length,count,'all entries must be applied before sending any give');
  items.rows.set('second',{entryId:'second',applied:true});items.context.failEntry='second';await items.click('data-c-deliver');assert.equal(items.sent.length,count+2,'one request per entry without retry');assert.match(items.dialogs.at(-1).message,/1\/2/);
  const mixed=harness('player');mixed.board.nodes.push({id:'item',type:'object',kind:'item'});await mixed.click('data-c-publish');await mixed.click('data-c-deliver');assert.deepEqual(mixed.sent.filter(p=>p.type==='reality-give-content').map(p=>p.entryId),['item'],'mixed board generation ignores player rules');
  const navigation=fs.readFileSync(__dirname+'/features/workspace/canvas-navigation.js','utf8');assert.ok(navigation.includes('data-c-publish'));assert.ok(navigation.includes('data-c-deliver'));
  const standalone=fs.readFileSync(__dirname+'/editor-host-template.html','utf8');assert.ok(standalone.includes("['reality-give-content','reality-publish-content']"));
  console.log('DELIVERY_ACTIONS_PASS separate publish/give, stable identity, rules publish only, draft/ground protection');
})().catch(e=>{console.error(e);process.exitCode=1;});
