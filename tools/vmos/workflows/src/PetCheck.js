// Scout only. Stop on the 10-stamina button until the launch receipt is validated.
 var fold=match('fold'), daily=fold&&match('dailyTab')&&!match('cityTab');
 if(s==='start'&&map&&!fold)return out('city','ENTER_CITY',647,1212);
 if((s==='city'||s==='start')&&town&&!fold&&match('side'))return out('panel','OPEN_SIDEBAR',14,548);
 if((s==='panel'||s==='start')&&fold&&!daily&&(match('wildActive')||match('cityTab')))return out('today','OPEN_DAILY',364,270);
 if((s==='panel'||s==='start'||s==='today')&&daily){
  var row=match('petHeader')&&match('petReady')&&match('petArrow');
  var next=match('petHeader2')&&match('petReady2')&&match('petArrow2');
  if(row===next)return out('skip','NO_SINGLE_READY_ROW',464,550);
  return out('map','OPEN_PET_ADVENTURE',405,row?601:674);
 }
 if(s==='skip'&&town&&!fold)return end('CITY_VERIFIED');
 if(s==='start'||s==='map'||s.indexOf('spot:')===0){
  if(!(match('petTitle')&&match('attempts')&&match('allyIcon')))return end('NO_PET_MAP');
  if(!match('fourLeft'))return end('ATTEMPTS_UNVERIFIED');
  // The chest motif is distinct from Ally Treasure at the lower right.
  var x=-1,y=-1;
  for(var r=37;r<177&&y<0;r++)for(var c=12;c<108;c++){
   if(match('chestCore',c-92,r-41)&&match('chestRim',c-92,r-41)){
     x=c*6;y=r*6;break;
   }
  }
  if(x<0)return end('NO_VERIFIED_SPOT');
  var spot='spot:'+x+':'+y;
  if(s.indexOf('spot:')!==0)return out(spot,'VERIFY_SPOT');
  if(s!==spot)return end('SPOT_MOVED');
  return out('inspect','INSPECT_TREASURE',x,y);
 }
 if(s==='inspect'){
  if(!(match('levelOne')&&match('threeHours')&&match('personal')&&match('selectPet')&&shade(264,1044,1)))return end('UNVERIFIED_SPOT_DETAILS');
  return out('select','VIEW_SELECTED_PET',357,1046);
 }
 if(s==='select'||s==='verify'){
  if(!(match('chooser')&&match('petList')&&match('selected')&&match('startCost')&&match('costTen')&&shade(257,1003,1)&&shade(457,1003,1)))return end('PET_OR_COST_CHANGED');
  if(s==='select')return out('verify','VERIFY_TEN_STAMINA');
  return end('READY_10_NO_START');
 }
