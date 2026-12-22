BEGIN {
 for(i=0;i<16;i++) d[substr("0123456789abcdef",i+1,1)]=i
 mask="@MASK@"
 ref="@REF@"
 blue="@BLUE@"
}
function byteval(s,i){return 16*d[substr(s,i,1)]+d[substr(s,i+1,1)]}
function valid(s){return length(s)==8 && s ~ /^ff[0-9a-f]+$/}
function absval(n){return n<0?-n:n}
NR==1 && ($1!="000002d0" || $2!="00000500" || $3!="00000001"){bad=1}
NR==461 {if(NF!=1 || $1!=2361616)bad=1;next}
NR>200 && NR<461 && (NR>455 || (NR-116)%20!=0){next}
NF!=720 || NR>461 {bad=1;next}
{
 y=NR-1
 if(y>=65 && y<200)for(x=540;x<680;x++){
   s=$(x+5)
   if(!valid(s))bad=1
   white[y*720+x]=(substr(s,3,2)>="e6" && substr(s,5,2)>="e6" && substr(s,7,2)>="e6")
 }
 if(y>=115 && y<455 && (y-115)%20==0)for(x=100;x<530;x+=50){
   s=$(x+5)
   if(!valid(s))bad=1
   for(j=3;j<=7;j+=2){
     v=byteval(s,j)
     if(absval(v-(d[substr(ref,n+1,1)]*16+8))>45)miss++
     if(absval(v-(d[substr(blue,n+1,1)]*16+8))>45)ibad++
     n++
     block[int((n-1)/27)]+=v
   }
 }
}
function score(x,y,    i,j,k,m){
 for(j=-24;j<=24;j+=4)for(i=-24;i<=24;i+=4){
   if(white[(y+j)*720+x+i]!=substr(mask,++k,1)+0 && ++m>12)return 99
 }
 return m+0
}
END{
 if(bad || NR!=461 || n!=459){print "STOP_CAPTURE";exit}
 best=99
 for(y=92;y<=172;y++)for(x=567;x<=652;x++){
   if(!white[y*720+x])continue
   m=score(x,y)
   if(m>12)continue
   if(found && (absval(x-firstx)>5 || absval(y-firsty)>5)){print "STOP_AMBIGUOUS";exit}
   if(!found){firstx=x;firsty=y;found=1}
   if(m<best){best=m;cx=x;cy=y;ties=1}
   else if(m==best)ties++
 }

 if(!found){print (miss>120 && ibad>120?"ABSENT":"STOP_TARGET");exit}
 if((miss<=28)+(ibad<=28)!=1){print "STOP_LAYOUT";exit}
 for(j=cy-20;j<=cy+20;j++)for(i=cx-20;i<=cx+20;i++){
   if(white[j*720+i]){sx+=i;sy+=j;cnt++}
 }
 if(cnt<490 || cnt>740){print "STOP_SHAPE";exit}
 x=int(sx/cnt+0.5);y=int(sy/cnt+0.5)
 if(absval(x-cx)>3 || absval(y-cy)>3){print "STOP_CENTER";exit}
 printf "%s %d %d",(miss<=28?"LEGEND":"INFANTRY"),x,y
 for(i=0;i<17;i++)printf " %d",int(block[i]/27)
 print ""
}
