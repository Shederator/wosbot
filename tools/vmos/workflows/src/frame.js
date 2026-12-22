function main(ctx){
 function get(k){return ctx[k]!=null?ctx[k]:(ctx.vars||{})[k]!=null?ctx.vars[k]:(ctx.variables||{})[k];}
 var abc='0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz_~';
 var m=MASKS;
 var pending='NONE',previous='NONE';
 var p=String(get('pixels')||'').trim().split(/\s+/), f=p[4]||'';
 var fg=String(get('foreground')||'').trim().split(/\s+/);
 var s=String(get('stage')||'');
 function out(next,reason,x,y){return {frameAt:/^\d{10}$/.test(p[3])?p[3]:'0',packet:pending,previous:previous,write:pending!=='NONE'?1:0,stage:next,reason:reason,x:x||0,y:y||0,stop:next==='end'?1:0,found:x?1:0};}
 function end(msg){return out('end',msg);}
 function match(k,dx,dy){
  var a=m[k];if(!a)return false;
  var q=a[4],sum=0,cap=q.length*a[3];
  for(var i=0;i<q.length;i++){
   var j=(a[1]+(dy||0)+Math.floor(i/a[2]))*120+a[0]+(dx||0)+i%a[2];
   if(j<0||j>=f.length)return false;
   sum+=Math.abs((abc.indexOf(f[j])&15)-(abc.indexOf(q[i])&15));
   if(sum>cap)return false;
  }
  return true;
 }
 function shade(x,y,c){
  var total=0;
  for(var j=-1;j<=1;j++) for(var i=-1;i<=1;i++)
   if((abc.indexOf(f[(Math.round(y/6)+j)*120+Math.round(x/6)+i])>>4)===c)total++;
  return total>=6;
 }
 if(!/^\d{10}$/.test(p[3])||!/^\d{10}$/.test(fg[1])||p.length!==8 || p[0]!=='P'||p[1]!=='720'||p[2]!=='1280'||p[7]!=='E'||!/^[0-9A-Za-z_~]{25680}$/.test(f)||
    fg[0]!=='READY'||!(fg[1]-p[3]>=0 && fg[1]-p[3]<=4))return end('INVALID_FRAME');
 var town=match('town')&&match('explore'), map=match('map')&&match('glass')&&match('explore');
 if(s==='start'&&!match('fold')&&match('snow'))return out('boot','WAIT_STARTUP');
 if(s==='boot')s='start';
 if(match('occupied')||match('teleport'))return end('UNSAFE_TILE_MENU');
 var welcome=match('greet')&&match('offline')&&match('payout')&&match('offlineOK')&&match('offlineX')&&shade(253,1026,2)&&shade(465,1026,2);
 if(s==='welcome')return welcome?out('income','CLAIM_OFFLINE',360,1025):end('WELCOME_CHANGED');
 if(welcome)return s==='start'?out('welcome','VERIFY_OFFLINE'):end('STOP_WELCOME');
 if(s==='income')s='start';
 ROUTE
 return end('STOP_UNRECOGNIZED_'+s);
}
