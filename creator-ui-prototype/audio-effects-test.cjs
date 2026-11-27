const assert=require('node:assert/strict');
const audio=require('./features/media/audio-effects.cjs');
const n={type:'effect',effect:'game_sound',target:'actor'};
for(const name of ['underwater','radio','echo']){const p=audio.builtin(name);assert.deepEqual(audio.parse(JSON.stringify(p)),p);}
for(const json of ['{"format":"wrong","version":1,"effects":[]}',JSON.stringify({...audio.builtin('radio'),script:'x'}),'x'.repeat(16385)])assert.throws(()=>audio.parse(json));
for(const categories of [[],['music','music'],['typo'],[5],{}])assert.throws(()=>audio.validateNode({...n,audioCategories:categories}));
audio.validateNode({...n,audioCategories:['music','record','voice_chat']});
for(const direction of ['send','receive','both'])audio.validateNode({...n,audioCategories:['voice_chat'],audioVoiceDirection:direction});
assert.throws(()=>audio.validateNode({...n,audioVoiceDirection:'invalid'}));
assert.notEqual(audio.signature({...n,audioVoiceDirection:'send'}),audio.signature({...n,audioVoiceDirection:'receive'}));
assert(!audio.defaultCategories.includes('voice_chat'));assert(audio.defaultCategories.includes('ambient'));
assert.equal(audio.signature({...n,audioCategories:['record','music']}),audio.signature({...n,audioCategories:['music','record']}));
assert.notEqual(audio.signature({...n,audioCategories:['music']}),audio.signature({...n,audioCategories:['record']}));
assert.throws(()=>audio.apply(n,'Game',audio.builtin('echo')));assert.throws(()=>audio.apply(n,'Game',{...audio.builtin('underwater'),pitch:1}));
const filtered=audio.apply({...n,audioCategories:['voice_chat']},'Game',audio.builtin('radio',true));
assert.deepEqual(filtered.audioCategories,['voice_chat']);assert.equal(filtered.mediaEffects.effects.length,2);
assert.deepEqual(audio.parse(audio.exportPreset(filtered,'Game')).effects,filtered.mediaEffects.effects);
assert(!Object.hasOwn(n,'mediaEffects'));assert(audio.continuous(n));assert(!audio.continuous({...n,mediaMode:'stop'}));
console.log('AUDIO_EFFECTS_PASS presets, strict validation, category isolation, signature, export/import and original draft preserved');
