// One batch of eight. No + button, stamina refill, troop deployment or store.
 var folded=match('fold');
 var board=match('intelTitle')&&match('refresh')&&match('max')&&match('staminaIcon');
 var marker=map&&!folded&&match('intelBadge')&&match('paw');
 if(s==='start'&&town&&!folded&&match('side'))return out('world','ENTER_WILDERNESS',648,1210);
 if((s==='start'||s==='world')&&marker)return out('open','OPEN_INTEL',664,864);
 if(s==='back'&&marker)return end('WORLD_VERIFIED');
 if(s==='rewards'){
  if(!(match('rewardTitle')&&match('lootExit')))return end('REWARDS_UNCONFIRMED');
  return out('done','INTEL_REWARDS_VERIFIED',361,1183);
 }
 if(s==='done'&&board)return out('back','EXIT_INTEL',41,39);
 if(!board)return end('NOT_INTEL');
 var inQueue=match('claimEight')&&shade(406,1212,2)&&shade(655,1212,2)&&match('executeOff');
 var ready=match('executeEight')&&match('staminaCost')&&match('noClaim')&&shade(75,1210,1)&&shade(312,1212,1);
 if(/^(start|open|spent|confirmClaim)$/.test(s)&&inQueue&&!ready){
   if(s==='confirmClaim')return out('rewards','CLAIM_EIGHT',535,1206);
   return out('confirmClaim','RECHECK_EIGHT_EARNED');
 }
 if(s==='spent'||s==='confirmClaim')return end('BATCH_UNCONFIRMED_NO_REPEAT');
 if(!(s==='start'||s==='open'||s.indexOf('verify:')===0))return end('UNEXPECTED_STAGE');
 var numbers=String(p[6]||'').split('_')[0].split('~');
 function digits(part,n,low,high){
   if(!/^(?:\.[1-9][0-9]?)+$/.test(part))return false;
   var a=part.slice(1).split('.');
   if(a.length!==n)return false;
   for(var i=0;i<n;i++)if(Number(a[i])<low||Number(a[i])>high)return false;
   return true;
 }
 if(!ready||inQueue||!digits(numbers[1],3,5,15)||!digits(numbers[2],2,8,20))
   return out('back','SKIP_UNVERIFIED_STAMINA_OR_COUNT',41,39);
 var target='verify:'+numbers[1]+':'+numbers[2];
 if(s.indexOf('verify:')!==0)return out(target,'VERIFY_EIGHT_STAMINA_ONLY');
 if(s!==target)return end('PRICE_OR_BALANCE_CHANGED');
 return out('spent','EXECUTE_EIGHT_ONCE',184,1206);
