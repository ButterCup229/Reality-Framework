const assert=require('node:assert/strict');
const Requests=require('./features/workspace/editor-requests.cjs');
function harness(){
  let listener,sequence=0;const peer={},sent=[],timers=new Map();
  const bridge=Requests.create({peer,listen:fn=>listener=fn,send:data=>sent.push(data),newId:()=>String(++sequence),
    schedule:(fn,delay)=>{const id=++sequence;timers.set(id,{fn,delay});return id;},cancel:id=>timers.delete(id)});
  return {bridge,peer,sent,timers,receive:(data,source=peer)=>listener({source,data}),expire:()=>[...timers.values()].forEach(t=>t.fn())};
}
(async()=>{
  const h=harness();
  const a=h.bridge.request('publish',{boardId:'a'},{response:'published'});
  const b=h.bridge.request('instance',{kind:'block'},{response:'instance-result',uncertain:true});
  assert.equal(h.bridge.count(),2);assert.equal(h.bridge.count('published'),1);
  const aid=h.sent[0].id,bid=h.sent[1].id;
  h.receive({id:aid,type:'published',ok:true},{});
  h.receive({id:aid,type:'instance-result',ok:true});
  h.receive({id:'unrelated',type:'published',ok:true});
  assert.equal(h.bridge.count(),2,'foreign frames, wrong reply types and unknown ids do not settle requests');
  h.receive({id:bid,type:'instance-result',ok:true,receipt:{revision:2}});
  assert.equal((await b).receipt.revision,2);assert.equal(h.timers.size,1);
  h.expire();const expired=await a;assert.equal(expired.ok,false);assert.equal(expired.timeout,true);
  assert.equal(h.bridge.count(),0);assert.equal(h.timers.size,0);assert.equal(h.sent.length,2,'timeouts never resend');
  h.receive({id:aid,type:'published',ok:true});assert.equal(expired.ok,false,'late replies cannot change a settled result');
  const c=h.bridge.request('apply',{}, {response:'applied',uncertain:true,timeoutMessage:'verify first'});
  h.expire();assert.equal((await c).uncertain,true);assert.equal((await c).message,'verify first');
  const stable=h.bridge.request('read',{}, {response:'read-result',id:'fixed'});
  assert.throws(()=>h.bridge.request('read',{}, {response:'read-result',id:'fixed'}),/身份正在使用/);
  h.receive({id:'fixed',type:'read-result',ok:false,message:'denied'});assert.equal((await stable).message,'denied');
  h.receive({id:'fixed',type:'read-result',ok:true});assert.equal(h.bridge.count(),0);
  const broken=Requests.create({peer:{},listen(){},send(){throw Error('send failed');},newId:()=> 'broken',
    schedule:fn=>{h.timers.set(1,fn);return 1;},cancel:id=>h.timers.delete(id)});
  assert.equal((await broken.request('apply',{}, {response:'result'})).message,'send failed');
  assert.equal(broken.count(),0);assert.equal(h.timers.size,0);
  console.log('EDITOR_REQUESTS_PASS correlated responses, peer/type isolation, timeout, late/duplicate replies, no retries, send failure cleanup');
})().catch(error=>{console.error(error);process.exitCode=1;});
