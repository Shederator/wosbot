 var now=Number(p[3]);
 var a6=String(p[6]||'').split('_'),raw=a6[1]||'NONE';
 var folded=match('fold');
 var cityPanel=folded&&match('cityTab')&&match('head')&&match('research')&&match('infantry')&&match('lancer')&&match('marksman');
 var dailyPanel=folded&&match('dailyTab')&&!match('cityTab');
 function enterCity(t) {
   if(t==='start'&&map&&!folded)return out('town','ENTER_CITY',648,1210);
   if((t==='start'||t==='town')&&!folded&&town&&match('side'))return out('panel','OPEN_SIDEBAR',16,548);
   if((t==='start'||t==='panel')&&(dailyPanel||folded&&match('wildActive')&&!match('cityTab')))return out('city','CITY_TAB',73,269);
   if(/^(start|town|panel|city)$/.test(t)&&cityPanel)return null;
   return end('STOP_EXPECT_CITY_'+t);
 }
 function ready(i) {
   var dy=(i-1)*12;
   if(match('completed',0,dy)&&match('green',0,dy)&&shade(391,633+dy*6,2))return -2;
   if(match('idle',0,(i-2)*12)&&match('arrow',0,dy))return -3;
   return 0;
 }
 function observe(){
   var times=[], read=String(get('countdowns')||'').split('.');
   if(read.length!==4 || read[0]!==p[3])return [-1,-1,-1];
   for(var i=0;i<3;i++){
     var val=ready(i),sec=Number(read[i+1]);
     times.push(val||((sec>0 && sec<86400 && match('arrow',0,(i-1)*12))?now+sec:-1));
   }
   return times;
 }
 function stamp(previousStage,restart){
   if(!cityPanel || !/^[a-f0-9]{1200}$/.test(p[5])||!unpack(raw))return end('CLOCK_NOT_VERIFIED');
   var seen=observe(), token=previousStage.split('/'), n=Number(token[1])||0, last=Number(token[2])||0;
   if(n>0 && (last>=now||now-last>45))return end('STALE_TIMER_SAMPLE');
   var baseline=n?token[3].split(',').map(Number):seen.slice();
   var agreed=n?token[4].split(',').map(Number):[-1,-1,-1];
   for(var i=0;i<3;i++){
     if(!n||seen[i]===-1)continue;
     if((seen[i]===baseline[i]&&seen[i]<0)||(seen[i]>now&&baseline[i]>now&&Math.abs(seen[i]-baseline[i])<=3))agreed[i]=Math.max(seen[i],baseline[i]);
     else { baseline[i]=seen[i];agreed[i]=-1; }
   }
   if(agreed.indexOf(-1)!==-1){
     if(n>=4)return out('clockFail','UNCERTAIN_CLOCK',464,548);
     return out('sample/'+(n+1)+'/'+now+'/'+baseline.join(',')+'/'+agreed.join(',')+'/'+restart,'CHECK_CLOCK');
   }
   if(restart>=0 && agreed[restart]<=now+60)return out('clockFail','NO_NEW_COUNTDOWN',464,548);
   var target=plan(raw,baseline,agreed,now,Math.random);
   if(!target)return end('CLOCK_REJECTED');
   pending=target.packet;previous=raw;
   return out('saved/'+target.packet,'DUE_UTC_SECONDS_'+target.due.join('_'));
 }
 if(/^sample\//.test(s))return stamp(s,Number(s.split('/')[5]));
 if(/^saved\//.test(s)){
   if(!cityPanel||s.slice(6)!==raw)return end('SAVE_OR_VIEW_UNCONFIRMED');
   return out('verify/'+raw,'CLOSE_AFTER_RECEIPT',464,548);
 }
 if(/^verify\//.test(s))return end(town&&!folded&&s.slice(7)===raw?'VERIFIED_DEADLINES':'SAVE_OR_VIEW_UNCONFIRMED');
 if(s==='clockFail')return end('NO_DEADLINE_CHANGE');
