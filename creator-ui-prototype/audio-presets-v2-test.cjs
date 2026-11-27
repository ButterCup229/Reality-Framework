const assert=require('node:assert/strict'),audio=require('./features/media/audio-effects.cjs'),pr=require('./features/media/prfpset-import.cjs');
for(const [type,spec]of Object.entries(audio.specs)){
 const effect=audio.effect({type,parameters:{}}),chain=audio.makeChain([effect]);assert.equal(chain.version,spec.version);
 const p=audio.preset({format:'reality.audio-preset',version:chain.version,effects:chain.effects});assert.deepEqual(audio.parse(JSON.stringify(p)),p);
 for(const [key,[,min,max]]of Object.entries(spec.params))for(const value of [min-1,max+1,NaN,Infinity,'1',null])assert.throws(()=>audio.effect({type,parameters:{[key]:value}}));
}
assert.throws(()=>audio.chain({version:1,effects:[{type:'reverb',parameters:{}}]}));
assert.throws(()=>audio.effect({type:'lowpass2',parameters:{stages:1.5}}));
assert.equal(audio.makeChain([audio.effect({type:'lowpass',parameters:{}})],2).version,2);
assert.equal(audio.makeChain(Array.from({length:16},()=>audio.effect({type:'peaking_eq',parameters:{}}))).effects.length,16);
assert.throws(()=>audio.makeChain(Array.from({length:3},()=>audio.effect({type:'reverb',parameters:{}}))));
for(const id of ['deep_water','telephone','hall','robot','clear_voice']){const p=audio.builtin(id);assert.equal(p.version,2);assert.deepEqual(audio.parse(JSON.stringify(p)),p);}
// Original compact fixtures mimic the referenced-object layout observed in Adobe/PR samples.
function sample({normalized=false,animated=false,variants=false,unknown=false,escape=false}={}){
 const channels=variants?[0,1,2]:[0],links=[],objects=[];
 channels.forEach((channel,i)=>{
  const f=10+i*10,c=f+1,p=f+2;links.push(`<FilterPreset Index="${channels.length-i}" ObjectRef="${f}"/>`);
  objects.push(`<FilterPreset ObjectID="${f}"><Component ObjectRef="${c}"/><FilterMatchName>${unknown?'unmapped-plugin':'Internal Lowpass'}</FilterMatchName></FilterPreset>
  <AudioFilterComponent ObjectID="${c}"><AudioComponent><ChannelType>${channel}</ChannelType><Component><DisplayName>${escape?'&lt;img src=x onerror=alert(1)&gt;':'Lowpass'}</DisplayName><Bypass>false</Bypass><Params><Param Index="1" ObjectRef="${p}"/></Params></Component></AudioComponent></AudioFilterComponent>
  <AudioComponentParam ObjectID="${p}"><Name>Cutoff</Name><RangeLocked>${normalized}</RangeLocked><UnitsString>Hz</UnitsString><IsTimeVarying>${animated}</IsTimeVarying><StartKeyframe>-91445760000000000,${normalized?.25:850},0,0</StartKeyframe><CurrentValue>9999</CurrentValue><Keyframes/></AudioComponentParam>`);
 });
 return `<?xml version="1.0"?><PremiereData Version="3"><TreeItem ObjectID="1"><TreeItemBase><Name>Example</Name><Data ObjectRef="2"/></TreeItemBase></TreeItem><FilterPresetItem ObjectID="2"><FilterPresets>${links.join('')}</FilterPresets></FilterPresetItem>${objects.join('')}</PremiereData>`;
}
const normal=pr.inspect(sample()).presets[0],converted=pr.convert(normal);assert.equal(converted.preset.effects[0].parameters.frequencyHz,850); // start keyframe, not CurrentValue
assert.equal(converted.preset.gain,1);assert.equal(converted.preset.pitch,0);
const normalized=pr.inspect(sample({normalized:true})).presets[0];assert.equal(pr.convert(normalized).preset,null);assert(normalized.sourceEffects[0].required.length);
const resolved=pr.convert(normalized,{'10':{type:'lowpass2',parameters:{frequencyHz:900}}});assert.equal(resolved.preset.effects[0].parameters.frequencyHz,900);
const variants=pr.inspect(sample({variants:true})).presets;assert.equal(variants.length,3);assert(variants.every(p=>pr.convert(p).preset.effects.length===1));
assert.equal(pr.convert(pr.inspect(sample({animated:true})).presets[0]).preset,null);
const unknown=pr.inspect(sample({unknown:true})).presets[0];assert.equal(pr.convert(unknown).preset,null);assert.equal(pr.convert(unknown,{'10':null}).preset.effects.length,0);
const opaque=pr.inspect(sample().replace('<AudioFilterComponent ObjectID="11">','<AudioFilterComponent ObjectID="11"><OpaqueData>private-state</OpaqueData>')).presets[0];
assert.equal(pr.convert(opaque).preset,null);assert.match(opaque.sourceEffects[0].issues[0],/私有状态/);
assert.throws(()=>pr.inspect(sample().replace('</FilterPresets>','<FilterPreset Index="2" ObjectRef="10"/></FilterPresets>')),/重复引用/);
const unknownBoolean=sample({unknown:true}).replace('<Params>','<Params><Param Index="0" ObjectRef="13"/>').replace('</PremiereData>','<AudioComponentParam ObjectID="13"><Name>Unrelated boolean</Name><CurrentValue>true</CurrentValue></AudioComponentParam></PremiereData>');
assert.equal(pr.convert(pr.inspect(unknownBoolean).presets[0]).preset,null,'Unknown parameter 0 is not automatically bypass');
assert(pr.inspect(sample({escape:true})).presets[0].sourceEffects[0].name.startsWith('<img'));
for(const bad of [sample().replace('<PremiereData','<!DOCTYPE x [<!ENTITY y SYSTEM "file:///secret">]><PremiereData'),sample().replace('Example','&unknown;'),sample().replace('</PremiereData>',''),sample().replace('ObjectID="12"','ObjectID="11"'),sample().replace('ObjectRef="12"','ObjectRef="999"'),sample().replace('Index="1"','Index="1" Index="1"'),'<PremiereData Version="3">'+'<A>'.repeat(40)+'</A>'.repeat(40)+'</PremiereData>','x'.repeat(pr.maxBytes+1)])assert.throws(()=>pr.inspect(bad));
console.log('AUDIO_PRESETS_V2_PASS current effect contracts, bounds, v1/v2 isolation, PR reference resolution, actual vs normalized values, layouts, explicit replacement, XML safety');
module.exports={sample};
