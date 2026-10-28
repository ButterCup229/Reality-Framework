// Isolated DOM integration: real capture/bubble propagation and production root
// dispatcher. No Minecraft client, file endpoint, or external network is used.
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {chromium}=require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const app=fs.readFileSync(path.join(__dirname,'features/workspace/canvas-app.js'),'utf8');
const presentation=fs.readFileSync(path.join(__dirname,'features/effects/canvas-status-presentation.js'),'utf8');
(async()=>{
  const browser=await chromium.launch({channel:'msedge',headless:true,args:['--disable-gpu']});
  try{
    for(const legacyRoot of [true,false]){
      const page=await browser.newPage();const errors=[];
      page.on('pageerror',error=>errors.push(error.message));
      await page.route(/^https?:\/\//,route=>route.abort());
      await page.setContent('<main id="root"><section id="rf-canvas-app"></section></main><aside id="outside"></aside>');
      await page.evaluate(()=>{
        window.root=document.querySelector('#root');
        window.model={view:'canvas',variables:[],canvas:{boardId:'b',boards:[{id:'b',nodes:[]}]}};
        window.commits=0;window.persisted=null;
        window.snapshot=()=>{};window.render=()=>{};window.persist=()=>{commits++;persisted=structuredClone(model);};
        window.RFEffectGroups={sync:()=>{}};window.uid=()=>'';
        window.esc=value=>String(value??'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('"','&quot;');
        for(const name of ['cAssetChange','cTriggerChange','cRangeChange','cMountChange','cAuthorChange','cProjectChange'])window[name]=()=>false;
      });
      await page.addScriptTag({content:app});
      await page.addScriptTag({content:legacyRoot?presentation.replace("document.addEventListener('change'","root.addEventListener('change'"):presentation});
      const result=await page.evaluate(()=>{
        const output=[];const section=document.querySelector('#rf-canvas-app');
        for(const effect of ['buff','status','behavior']){
          const node={id:'actual-node',type:'effect',effect,value:7,duration:40,target:'actor'};
          model.canvas.boards[0].nodes=[node];section.innerHTML=cStatusPresentationEditor(node);
          const emit=(key,value,container=section)=>{
            const field=container.querySelector(`[data-c-status-presentation="${key}"]`);
            if(field.type==='checkbox')field.checked=value;else field.value=value;
            field.dispatchEvent(new Event('change',{bubbles:true,cancelable:true}));
          };
          const before=commits;
          emit('visible',true);emit('name','自定义名称');emit('description','完整描述\n第二行');emit('icon','item:minecraft:apple');
          output.push({effect,commits:commits-before,node:structuredClone(node),saved:structuredClone(persisted?.canvas.boards[0].nodes[0]??null)});
          const unchanged=JSON.stringify(node),count=commits;
          document.querySelector('#outside').innerHTML=cStatusPresentationEditor(node);emit('name','outside',document.querySelector('#outside'));
          model.view='database';emit('name','not canvas');model.view='canvas';
          output.at(-1).scopeProtected=unchanged===JSON.stringify(node)&&commits===count;
        }
        return output;
      });
      assert.deepEqual(errors,[]);
      for(const row of result){
        assert.equal(row.commits,legacyRoot?0:4,`${row.effect}: document capture must reach the actual commit path before root capture consumes it`);
        assert.equal(row.scopeProtected,true,'only changes inside the current canvas may write');
        if(legacyRoot){assert.equal(row.node.presentation,undefined);continue;}
        assert.deepEqual(row.node.presentation,{visible:true,name:'自定义名称',description:'完整描述\n第二行',icon:'item:minecraft:apple'});
        assert.deepEqual(row.saved,row.node,'the normal persistence callback receives every authored field');
        assert.equal(row.node.value,7);assert.equal(row.node.duration,40);assert.equal(row.node.target,'actor');
      }
      await page.close();
    }
    console.log('STATUS_PRESENTATION_PROPAGATION_BROWSER_PASS real DOM capture, production root dispatcher, persisted buff/status/behavior metadata, scope protection; old root registration reproduces loss');
  }finally{await browser.close();}
})().catch(error=>{console.error(error);process.exitCode=1;});
