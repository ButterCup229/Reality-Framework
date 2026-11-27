  const cConditionalClockStates=new Map();
  function cConditionalClockKey(n){
    const lane=n.itemArea?'area:'+cTargetPlayer():cBoard().scope==='world'?'world':cBoard().form==='ground'?'ground':cPhysicalTrigger(n)?cPhysicalIdentityKey(n,'tick'):cPotionTrigger(n)?JSON.stringify([model.actor,cPotionPreviewTarget(n,'tick')??null]):model.actor;
    return 'conditional-clock:'+cBoard().id+':'+n.id+':'+lane;
  }
  function cObserveConditionalClocks(){
    const b=cBoard(),now=b.timerElapsed??0,active=new Set(),actor=model.actor;
    try{for(const who of ['a','b']){model.actor=who;for(const n of b.nodes){
      if(n.type!=='trigger')continue;
      // A held-item board represents one physical stack. Selecting another holder
      // transfers that stack and cancels the previous holder's uncompleted interval.
      const kinds=cTriggerOwnerKinds(n);if(kinds.size===1&&kinds.has('item')&&b.form!=='ground'&&who!==actor)continue;
      const plan=RFConditionalClocks.plan(b,n,RFGraph);if(!plan)continue;
      const key=cConditionalClockKey(n);if(active.has(key))continue;active.add(key);
      const old=cConditionalClockStates.get(key),saved=b.triggerRuntime?.[key];
      const prior=old?.signature===plan.signature?old.state:null;
      if(prior&&saved?.signature===plan.signature&&saved.last!=null&&(prior.last==null||saved.last>prior.last))prior.last=saved.last;
      const read=(source,ref)=>cRead(RFGraph.globalCombination(b)&&source==='target'?'actor':source,ref);read.position=cRead.position;
      // Incomplete authoring input is an unarmed clock. The normal graph diagnostics
      // report the invalid field; it must not prevent drawing/editing the entire board.
      let open=false;try{open=(!n.itemArea||cSpatialAudience(n))&&plan.open(read)&&(n.players?.mode!=='range'||RFGraph.inRegion(n.players.region,read)===true);}catch(error){}
      cConditionalClockStates.set(key,{plan,signature:plan.signature,state:RFConditionalClocks.observe(open,now,prior)});
    }}}finally{model.actor=actor;}
    for(const key of cConditionalClockStates.keys())if(key.startsWith('conditional-clock:'+b.id+':')&&!active.has(key))cConditionalClockStates.delete(key);
  }
  function cConditionalClockInput(n,event){
    const key=cConditionalClockKey(n),entry=cConditionalClockStates.get(key);if(!entry||event!=='tick'||n._sequence)return null;
    const sampled=RFConditionalClocks.sample(entry.state.started!=null,cBoard().timerElapsed??0,entry.plan.period,entry.state);
    // The ordinary simulation transaction commits this pulse only when its outputs succeed.
    if(cTriggerTransitions)cTriggerTransitions.set(key,{...sampled.next,signature:entry.signature});
    return sampled.fire;
  }
  cRead.conditionalClockInput=cConditionalClockInput;
