 var fold=match('fold'),daily=fold&&match('dailyTab')&&!match('cityTab');
 var signs=match('leftSign')&&match('rightSign')&&match('trekBack');
 var pop=match('freeHeader')&&match('freeTimes')&&match('paidBelow')&&match('crateX');
 if(s==='start'&&!fold&&map)return out('city','ENTER_CITY',648,1213);
 if((s==='city'||s==='start')&&!fold&&town&&match('side'))return out('panel','OPEN_SIDEBAR',15,549);
 if((s==='panel'||s==='start')&&fold&&!daily&&(match('wildActive')||match('cityTab')))return out('today','OPEN_DAILY',364,270);
 if((s==='panel'||s==='start'||s==='today')&&daily){
   if(!match('trekTitle')||!match('freeLabel')||!match('freeCheck')||!shade(392,555,2))return out('skip','NO_FREE_ROW',464,550);
   return out('board','OPEN_FREE_TREK',405,558);
 }
 if(s==='board'&&signs&&match('token'))return out('supply','INSPECT_TREK',536,39);
 if((s==='supply'||s==='check'||s==='claimed')&&pop){
   if(match('nextSupply')&&!match('greenFree')&&match('blank'))return out('exitBoard',s==='claimed'?'NEXT_SUPPLY_CONFIRMED':'COOLDOWN',692,435);
   if(s==='claimed')return end('NO_RECEIPT_NO_REPEAT');
   if(!match('greenFree')||!shade(525,597,2)||!shade(625,593,2))return end('NO_GREEN_FREE_CLAIM');
   if(s==='supply')return out('check','VERIFY_FREE_10');
   return out('claimed','CLAIM_FREE_10',574,594);
 }
 if(s==='exitBoard'&&signs)return out('finish','BACK_TO_CITY',41,39);
 if((s==='finish'||s==='skip')&&town&&!fold)return end('CITY_VERIFIED');
