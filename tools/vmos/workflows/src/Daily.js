// The WOS missions run has no tutorial, ring, or free-form motion target.
 var folded=match('fold');
 if(s==='start'&&map&&!folded)return out('town','ENTER_CITY',648,1210);
 if((s==='start'||s==='town')&&town&&!folded&&match('side')&&match('missionsIcon'))
   return out('missions','OPEN_MISSIONS',43,1049);
 if(s==='exit'&&town&&!folded)return end('CITY_VERIFIED');
 if(s==='exit')return end('EXIT_UNVERIFIED');
 var growth=match('growthTitle')&&match('growthPair'),daily=match('dailyTitle')&&match('dailyPair');
 if(!match('missionsX')||growth===daily)return end('UNKNOWN_MISSIONS');
 var t=s.split('/'),which=growth?'growth':'daily',other=growth?'daily':'growth';
 if(t[0]==='switch'&&t[1]!==which)return end('TAB_UNCHANGED');
 if(t[0]==='claim'&&t[1]!==which)return end('PANEL_CHANGED');
 if(!/^(start|missions|switch|claim|recheck)$/.test(t[0]))return end('OTHER_VIEW');
 var visited=t[2]||'first',cnt=Number(t[3]||'0');
 var ylist=growth?[341,578,744,910]:[578,744,910];
 function reward(y){
   var dy=Math.round((y-578)/6);
   return shade(542,y,2)&&shade(648,y,2)&&
      (match('claimText',0,dy)||match('claimText',0,dy-1)||match('claimText',0,dy+1));
 }
 for(var i=0;i<ylist.length;i++){
   var y=ylist[i];
   if(!reward(y))continue;
   // A repeated unchanged button is never proof a claim went through.
   if(cnt>=5||t[0]==='recheck'&&Number(t[4])===y)return end('NO_REPEAT_CLAIM');
   if(t[0]!=='claim')return out('claim/'+which+'/'+visited+'/'+cnt+'/'+y,'VERIFY_EARNED');
   if(y!==Number(t[4]))return end('REWARD_MOVED');
   return out('recheck/'+which+'/'+visited+'/'+(cnt+1)+'/'+y,'CLAIM_EARNED',596,y);
 }
 if(t[0]==='claim')return end('CLAIM_CHANGED');
 if(visited==='second')return out('exit','CLOSE_MISSIONS',687,122);
 return out('switch/'+other+'/second/'+cnt,'OPEN_'+other.toUpperCase(),growth?476:243,1134);
