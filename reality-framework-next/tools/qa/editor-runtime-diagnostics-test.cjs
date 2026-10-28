const assert=require('node:assert/strict'),create=require('../editor-runtime-diagnostics.cjs');
class Node {
  constructor(tag){this.tag=tag;this.style={};this.children=[];this.events={};this.textContent='';}
  set innerHTML(value){throw Error('Untrusted diagnostics must never use HTML');}
  append(...children){this.children.push(...children);}
  after(node){this.next=node;}
  replaceChildren(...children){this.children=children;}
  setAttribute(key,value){this[key]=value;}
  addEventListener(event,fn){this.events[event]=fn;}
  focus(){this.focused=true;}
  select(){this.selected=true;}
}
(async()=>{
  const anchor=new Node('details'),document={createElement:tag=>new Node(tag)};let requests=0,reject=false;
  const response={available:true,tick:'40',total:201,pending:199,failed:1,uncertain:1,omitted:1,rows:[{id:'id',source:'item',blueprint:'template',program:'input',instance:'source',actor:'A',target:'B',participantState:'item_owner',dimension:'minecraft:overworld',created:'1',due:'40',remainingTicks:'0',status:'FAILED',destroyed:false,reason:'<img src=x onerror=alert(1)>'}]};
  const ui=create(document,anchor,async()=>{requests++;if(reject)throw Error('<script>denied</script>');return response;});
  assert.equal(requests,0,'opening the editor does not query a closed panel');assert.equal(ui.copyButton.disabled,true);ui.panel.events.toggle();assert.equal(requests,0);
  await ui.refresh();assert.equal(requests,1);assert.match(ui.message.textContent,/另有 1 条/);assert.equal(ui.list.children[0].children[1].textContent,response.rows[0].reason);assert.equal(ui.copyButton.disabled,false);assert.equal(ui.report.hidden,true);
  ui.copyButton.onclick();assert.equal(ui.report.hidden,false);assert.equal(ui.report.selected,true);assert.match(ui.report.value,/物理延迟诊断/);assert.match(ui.report.value,/<img/);
  response.available=false;await ui.refresh();assert.match(ui.message.textContent,/未就绪/);assert.equal(ui.list.children.length,0);
  response.available=true;response.total=0;response.rows=[];response.omitted=0;await ui.refresh();assert.match(ui.list.children[0].textContent,/不代表所有类型/);
  reject=true;await ui.refresh();assert.equal(ui.list.children.length,0);assert.equal(ui.report.value,'');assert.equal(ui.report.hidden,true);assert.equal(ui.copyButton.disabled,true);assert.equal(ui.refreshButton.disabled,false);assert.match(ui.message.textContent,/<script>denied<\/script>/);
  let resolve;const slow=create(document,anchor,()=>new Promise(r=>resolve=r));const pending=slow.refresh();assert.equal(slow.refreshButton.disabled,true);await slow.refresh();resolve(response);await pending;assert.equal(slow.refreshButton.disabled,false);
  let recoveries=0,reads=0,fail=false;const row={...response.rows[0],id:'wait-1',recoveryToken:'token',groupBranches:2,status:'FAILED'};
  const recovery=create(document,anchor,async()=>{reads++;return {...response,total:1,rows:[row]};},async request=>{recoveries++;assert.deepEqual(request,{task:'wait-1',token:'token',reason:'manual review',confirm:true});if(fail)throw Error('timeout');return {branches:2,archive:'deferred-recovery/id.json'};});
  await recovery.refresh();let action=recovery.list.children[0].children.at(-1),reason=action.children[2],check=action.children[3].children[0],submit=action.children[4];
  assert.equal(submit.disabled,true);await submit.onclick();assert.equal(recoveries,0);
  check.checked=true;check.onchange();assert.equal(submit.disabled,true);reason.value='manual review';reason.oninput();assert.equal(submit.disabled,false);
  await submit.onclick();assert.equal(recoveries,1);assert.equal(reads,2);assert.match(recovery.message.textContent,/已放弃 2/);
  action=recovery.list.children[0].children.at(-1);reason=action.children[2];check=action.children[3].children[0];submit=action.children[4];check.checked=true;reason.value='manual review';reason.oninput();fail=true;
  await submit.onclick();assert.equal(recoveries,2);assert.equal(reads,2,'an uncertain write never automatically retries or refreshes');assert.equal(recovery.list.children.length,0);assert.equal(recovery.copyButton.disabled,true);assert.match(recovery.message.textContent,/不会自动重试/);
  console.log('EDITOR_RUNTIME_DIAGNOSTICS_UI_PASS manual-only, no concurrent reads, text-only rendering, copyable report, unavailable state and revoked-session cleanup');
})().catch(error=>{console.error(error);process.exitCode=1;});
