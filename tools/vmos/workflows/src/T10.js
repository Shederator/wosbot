// One due camp per run. Never start from a detached open training form.
 var clock=unpack(raw),which=-1,soon=Infinity,tag=s.split(':'),step=tag[0];
 if(!clock||!clock[0]||clock[0]>now+2)return end('NO_VERIFIED_DEADLINES');
 if(now-clock[0]>5400)return end('NEED_HOURLY_REFRESH');
 var missing=false;
 for(var i=0;i<3;i++){
   var k=i*2+1,due=clock[k]+clock[k+1];
   var troop=['I','L','M'][i];
   if(!m['camp'+troop]||!m['bubble'+troop]){
     if(clock[k]&&due<=now)missing=true;
     continue;
   }
   if(clock[k]&&due<soon){soon=due;which=i;}
 }
 if(which<0||now<soon)return end(missing?'CAMP_REFERENCE_REQUIRED':'NOT_DUE');
 if(tag.length>1 && (Number(tag[1])!==which||Number(tag[2])!==soon))return end('CLOCK_CHANGED');
 var suffix=':'+which+':'+soon;
 var kind=['I','L','M'][which],type=['INFANTRY','LANCER','MARKSMAN'][which];
 function go(step,reason,x,y){return out(step+suffix,type+'_'+reason,x,y);}
 var panel=rowPanel();
 function rowPanel(){return cityPanel?ready(which):0;}
 var title=match('back')&&match('fc')&&match('title'+kind)&&match('active'+kind);
 var apex=title&&match('xBadge')&&match('tier'+kind)&&match('xActive');
 var queue=title&&match('speedLabel')&&match('cancelRed')&&(match('training')||match('timeLeft'));
 if(/^(start|town|panel|city)$/.test(step)){
   var nav=enterCity(step);
   if(nav)return nav;
   if(panel!==-2 && panel!==-3)return stamp('',-1);
   return out('ready'+suffix+':'+(-panel),type+'_CHECK_READY_'+(-panel));
 }
 if(step==='ready'){
   if(!cityPanel||-panel!==Number(tag[3]))return end('PANEL_CHANGED');
   if(panel===-2)return go('bubble','LOCATE_COMPLETION',404,560+73*which);
   if(panel===-3)return go('camp','OPEN_IDLE',404,560+73*which);
   return end('NOT_READY');
 }
 if(step==='bubble'||step==='bubbleCheck'){
   var icon=match('bubble'+kind),camp=match('camp'+kind);
   if(!town||folded||!icon||!camp)return end('UNVERIFIED_CAMP_BUBBLE');
   if(step==='bubble')return go('bubbleCheck','VERIFY_COMPLETION');
   return go('collected','COLLECT',359,574);
 }
 if(step==='collected'&&town&&!folded&&match('side')&&!match('bubble'+kind))return go('idle','RECHECK_COLLECTION',16,548);
 if(step==='idle'&&cityPanel&&panel===-3)return go('camp','IDLE_CONFIRMED',404,560+73*which);
 if(step==='camp'&&town&&!folded&&match('camp'+kind)&&match('details')&&match('upgrade')&&(match('campButton')||match('markedButton'))&&(match('helmet')||match('hand')))
   return go('form','INSPECT_TRAINING',482,852);
 if(step==='form'||step==='confirm'){
   if(queue)return go('return','ALREADY_TRAINING',40,40);
   if(!apex)return end('T10_NOT_SELECTED');
   var cost=a6[0].split('.').map(Number);
   var available=cost.length===5&&cost[0]===0&&cost[1]>120&&cost[2]>120&&cost[3]>120&&cost[4]>120;
   var common=match('meatCost')&&match('woodCost')&&match('coalCost')&&match('ironCost');
   var button=match('yellowFinish')&&match('trainClock')&&!match('speedLabel')&&(match('trainLabel')||match('trainCue'))&&shade(402,1116,1)&&shade(650,1115,1);
   if(!available||!common||!match('maxBatch')||!match('number')||!button)return go('hold','COST_OR_LAYOUT_UNVERIFIED',40,40);
   if(step==='form')return go('confirm','VERIFY_ORDINARY_COST');
   return go('receipt','TRAIN_857_T10',455,1107);
 }
 if(step==='receipt'){
   if(!queue)return end('START_UNCONFIRMED_NEVER_RETRY');
   return go('return','RUNNING_VERIFIED',40,40);
 }
 if(step==='hold'&&town&&!folded)return end('SKIPPED_NO_SPEND');
 if(step==='return'&&town&&!folded&&match('side'))return go('clock','READ_NEW_TIMER',16,548);
 if(step==='clock'&&cityPanel)return stamp('',which);
