// Packet: epoch of observation and three pairs (training end UTC, delay seconds).
// Zero means there has never been a validated finish for that row.
function unpack(raw){
 if(raw==='NONE')return [0,0,0,0,0,0,0];
 if(!/^[1-9]\d{9}(?:\.(?:0|[1-9]\d{9})\.(?:0|[1-9]\d{1,2})){3}$/.test(raw))return null;
 var a=raw.split('.').map(Number);
 for(var i=1;i<7;i+=2)if(a[i]?(a[i+1]<60||a[i+1]>240||a[i]>a[0]+86400||a[i]<a[0]-86400):a[i+1]!==0)return null;
 return a;
}
function plan(raw,first,second,now,rnd){
 var a=unpack(raw);
 if(!a||a[0]>now||second.length!==3||first.length!==3)return null;
 var changed=false, states=[],b=a.slice();
 for(var i=0;i<3;i++){
   var pos=i*2+1,old=a[pos],d=a[pos+1],end=second[i];
   if(end>now && end-now<=86399 && first[i]>0 && Math.abs(end-first[i])<=3){
     var verified=Math.max(first[i],end);
     if(!old||old<now-15){d=60+Math.floor(rnd()*181);}
     if(old && Math.abs(verified-old)<=4){verified=old;}
     b[pos]=verified;b[pos+1]=d;
     changed=true;states.push('ACTIVE');
   }else if((end===-2||end===-3)&&first[i]===end){
     // A confirmed ready row has no visible countdown. Start a full wait
     // when the last end is unknown, contradicted or outside the valid window.
     if(!old||old>now+5||old<now-86400){b[pos]=now;b[pos+1]=60+Math.floor(rnd()*181);}
     changed=true;states.push(end===-2?'COMPLETED':'IDLE');
   }else states.push('UNKNOWN');
 }
 if(!changed||states.indexOf('UNKNOWN')!==-1)return null;
 // Project overlapping windows into a valid order. With identical finish
 // times, 60, 150 and 240 are the only three distinct 90-second slots.
 var order=[1,3,5].sort(function(x,y){return b[x]-b[y];});
 var prior=0,latest=Infinity,cap=[];
 for(var z=2;z>=0;z--){
   var u=order[z];
   latest=Math.min(b[u]+240,latest-90);
   cap[z]=latest;
 }
 for(var k=0;k<3;k++){
   var j=order[k];
   var low=Math.max(prior+90,b[j]+60);
   if(!b[j]||low>cap[k])return null;
   prior=Math.max(low,Math.min(cap[k],b[j]+b[j+1]));
   b[j+1]=prior-b[j];
 }
 b[0]=now;
 return {packet:b.join('.'),states:states,due:[b[1]+b[2],b[3]+b[4],b[5]+b[6]],refresh:now+3600};
}
