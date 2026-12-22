 if(match('fold'))return end('SIDEBAR_OPEN');
 if(s==='start' && map)return out('town','ENTER_CITY',650,1215);
 if((s==='start'||s==='town'||s.indexOf('bubble:')===0)&&town&&match('side')){
  var target=null;
  for(var y=26;y<154;y++)for(var x=12;x<94;x++){
    if(!match('bubble',x-61,y-32))continue;
    if(target&&(Math.abs(target[0]-x)>2||Math.abs(target[1]-y)>2))return end('AMBIGUOUS');
    target=[x,y];
  }
  if(!target)return end('NO_READY_CHEST_VISIBLE');
  var next='bubble:'+target[0]+':'+target[1];
  if(s.indexOf('bubble:')!==0)return out(next,'VERIFY_IDLE_CHEST');
  // These two observed bubble positions differ by one cell on the native grid.
  var a=s.split(':');
  if(!/^bubble:\d{2}:\d{2,3}$/.test(s)||Math.abs(target[0]-Number(a[1]))>1||Math.abs(target[1]-Number(a[2]))>1)
    return end('CHEST_MOVED');
  return out('income','OPEN_IDLE',(target[0]+6)*6,(target[1]+6)*6);
 }
 if((s==='income'||s==='start'||s==='confirm')&&match('idle')&&match('claim')&&shade(255,924,2)&&shade(468,924,2)){
  if(!match('max'))return out('back','NOT_FULL',628,295);
  if(s!=='confirm')return out('confirm','VERIFY_FREE_CLAIM');
  return out('rewards','CLAIM_IDLE',360,924);
 }
 if(s==='rewards'&&match('loot')&&match('exit'))return out('back','COLLECTED',360,1183);
 if(s==='back'&&match('exp'))return out('done','RETURN_CITY',40,40);
 if((s==='back'||s==='done')&&town)return end('CITY_VERIFIED');
 if(s==='start'&&match('exp')&&match('disabled'))return out('done','COOLDOWN',40,40);
