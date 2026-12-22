 if(match('fold'))return end('SIDEBAR_OPEN');
 var busy=match('busyBar')||match('icon')||match('march')||match('idleMarch')||match('gathering')||match('active');
 if(s==='start'&&town&&match('side'))return out('map','OPEN_WILDERNESS',652,1210);
 if((s==='start'||s==='map'||s==='recheck')&&map){
   if(busy)return end('MARCH_BUSY');
   if(s!=='recheck')return out('recheck','RECHECK_MARCHES');
   return out('select','OPEN_SEARCH',44,875);
 }
 if(s==='deployed'){
   if(match('map') && (match('march')||match('idleMarch')))return out('watch','RECHECK_MARCH_INDICATOR');
   return end('DEPLOY_UNCONFIRMED');
 }
 if(s==='watch')return end(match('map')&&(match('march')||match('idleMarch'))?'MARCH_VERIFIED':'DEPLOY_UNCONFIRMED');
 var right=match('meat')&&match('meatlabel')&&match('wood');
 var center=match('centered')&&match('centerLabel')&&match('centerWood');
 var menu=match('search')&&right!==center;
 var selected=right?match('bracket'):match('centerBracket');
 if(s==='select'&&menu&&!selected)return out('level','SELECT_MEAT',right?402:358,904);
 if((s==='select'||s==='level'||/^add[1234]$/.test(s))&&menu&&selected&&match('only')){
   if(match('slider') && match('five'))return out('tile','SEARCH_LEVEL_5',360,1213);
   if(match('plus')){
     if((s==='select'||s==='level')&&match('min')&&match('one'))return out('add1','LEVEL_UP',486,1054);
     if(/^add[123]$/.test(s))return out('add'+(Number(s[3])+1),'LEVEL_UP',486,1054);
   }
   return end('UNSUPPORTED_LEVEL');
 }
 if(s==='tile'||s==='verifyTile'){
   if(!menu||!selected||!match('only')||!match('farm')||!match('gatherer')||!match('noneText')||!match('capacity')||!match('gather')||!shade(299,629,1))return end('NO_SAFE_FARM');
   if(s==='tile')return out('verifyTile','VERIFY_FREE_TILE');
   return out('squad','GATHER_MEAT',358,628);
 }
 if(s==='squad'||s==='verifySquad'){
   if(!match('formation')||!match('ratio')||!match('meatIcon')||!match('deploy')||!shade(438,1210,1))return end('NO_SAFE_DEPLOY');
   if(s==='squad')return out('verifySquad','CHECK_MEAT_FORMATION');
   return out('deployed','SEND_ONE_MARCH',553,1214);
 }
