const RFPlayerIdentity = (() => {
  function validPlayerId(value){return typeof value==='string'&&(!value||/^[A-Za-z0-9_]{1,16}$/.test(value)||/^[0-9a-f]{32}$/i.test(value)||/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(value));}
  function playerMatches(b,read,role){const id=b.nodes.find(n=>n.type==='object'&&n.kind==='player')?.playerId;if(!id)return true;const current=read.playerIdentity?.(role);const keys=typeof current==='string'?[current]:[current?.id,current?.name];const canonical=x=>String(x).replaceAll('-','').toLowerCase();return keys.some(x=>x&&canonical(x)===canonical(id));}
  return {validPlayerId, playerMatches};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=RFPlayerIdentity;
