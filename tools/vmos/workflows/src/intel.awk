# Count separate numeric groups without copying the screen to storage.
NR>=21 && NR<=60 { for(j=589;j<=664;j++) avail[j]+=white($j) }
NR>=1210 && NR<=1248 { for(j=194;j<=255;j++) cost[j]+=white($j) }
function groups(hist,lo,hi,minw,maxw,minink,maxink,  j,a,width,ink,n) {
 for(j=lo;j<=hi+1;j++){
  if(hist[j]>=2){if(!a)a=j;ink+=hist[j]}
  else if(a){
   width=j-a
   if(width<minw || width>maxw || ink<minink || ink>maxink)return "x"
   n=n "." width
   a=0;ink=0
  }
 }
 return n?n:"x"
}
