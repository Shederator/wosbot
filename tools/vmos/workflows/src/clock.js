// The sidebar has three fixed 100 x 16 white-on-dark time bands. Accept only
// six sharply classified digits with a valid duration, twice on separate frames.
var digits=DIGITS;
function decodeTime(band,allowDays) {
 if(!/^[0-9a-f]{400}$/.test(band))return -1;
 var bits=[], spans=[], groups=[], i,j,k,row,lo,hi,x,ink;
 for(i=0;i<band.length;i++) {
  var nibble=parseInt(band.charAt(i),16);
  for(k=3;k>=0;k--)bits.push((nibble>>k)&1);
 }
 for(x=0;x<=100;x++){
   ink=0;
   for(row=0;row<16;row++)ink+=x<100?bits[row*100+x]:0;
   if(ink>0 && lo==null)lo=x;
   if(ink===0 && lo!=null){
    if(x-lo>=3)spans.push([lo,x]);
    lo=null;
   }
 }
 // On the VMOS font, two consecutive fours can touch at their crossbars.
 // Split only a 23/24px span, then require both halves to be strong fours.
 var fused=-1;
 if(spans.length===5||allowDays&&spans.length===7){
  for(i=0;i<spans.length;i++){
   lo=spans[i][0];hi=spans[i][1];
   if(hi-lo!==23&&hi-lo!==24)continue;
   if(fused!==-1)return -1;
   var pivot=lo+12,bridge=0;
   for(j=0;j<16;j++)if(bits[j*100+pivot-1]&&bits[j*100+pivot])bridge++;
   if(bridge<1||bridge>2)return -1;
   spans.splice(i,1,[lo,pivot],[pivot,hi]);fused=i;
  }
 }
 var size=spans.length;
 if(size!==6&&!(allowDays&&size===8))return -1;
 if(spans[0][0]<(allowDays?1:3)||spans[size-1][1]>(allowDays?99:98))return -1;
 var value='';
 for(i=0;i<size;i++){
   lo=spans[i][0];hi=spans[i][1];
   var width=hi-lo,rows=[],sum=0;
   for(row=0;row<16;row++) {
    var num=0;
    for(x=lo;x<hi;x++){num=2*num+bits[row*100+x];sum+=bits[row*100+x];}
    rows.push(num);
   }
   if(width<3||width>12||sum<19||sum>93)return -1;
   var best=9999,runner=9999,key='';
   for(j=0;j<digits.length;j++){
    var variants=digits[j], error=9999;
    for(k=0;k<variants.length;k++){
     var sample=variants[k],w=sample[0];
     if(Math.abs(width-w)>2)continue;
     for(var shift=Math.min(0,width-w);shift<=Math.max(0,width-w);shift++){
      var dist=0;
      for(row=0;row<16 && dist<error;row++) {
       var xor=shift<0?(rows[row]<<(-shift))^sample[1+row]:rows[row]^(sample[1+row]<<shift);
       while(xor){xor&=xor-1;dist++;}
      }
      if(dist<error)error=dist;
     }
    }
    if(error<best){runner=best;best=error;key=j===10?'d':String(j);}
    else if(error<runner)runner=error;
   }
   if(best>24 || runner-best<4)return -1;
   if(fused>=0&&(i===fused||i===fused+1)&&(key!=='4'||best>10||runner-best<22))return -1;
   value+=key;
 }
 var days=0;
 if(size===8){
   if(!/^[1-9]d/.test(value))return -1;
   days=Number(value.charAt(0));value=value.slice(2);
 }
 if(!/^[0-2][0-9][0-5][0-9][0-5][0-9]$/.test(value)||Number(value.slice(0,2))>=24)return -1;
 return days*86400+Number(value.slice(0,2))*3600+Number(value.slice(2,4))*60+Number(value.slice(4));
}
