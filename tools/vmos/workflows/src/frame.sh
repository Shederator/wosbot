# Read the full visual state and the three small timer bands in one native frame.
ingame() { dumpsys window | grep -E 'mCurrentFocus.*com[.]gof[.]global/' >/dev/null; }
if ! ingame; then echo BACKGROUND; exit 0; fi
size=$(wm size | awk '/[0-9]+x[0-9]+/{s=$NF}END{print s}')
if [ "$size" != "720x1280" ]; then echo SIZE; exit 0; fi
stamp=$(date +%s)
pixels=$(screencap | od -An -j16 -v -tx4 -w2880 | awk '
BEGIN {
  hex="0123456789abcdef"
  codes="0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz_~"
  for (i=1;i<=16;i++) d[substr(hex,i,1)]=i-1
}
function code(p, b,g,r,c) {
  b=d[substr(p,3,1)]; g=d[substr(p,5,1)]; r=d[substr(p,7,1)]
  c=(b>=10 && b-r>=4 && g-r>=2)?16:((g>=7 && g-r>=3 && g-b>=3)?32:((r>=8 && r-b>=3 && g>=4)?48:0))
  return substr(codes,1+c+int((r+g+g+b)/4),1)
}
function white(p) {
  return (d[substr(p,3,1)]>=13 && d[substr(p,5,1)]>=13 && d[substr(p,7,1)]>=13)?1:0
}
function funds(i,p, b,g,r) {
  b=d[substr(p,3,1)];g=d[substr(p,5,1)];r=d[substr(p,7,1)]
  if(r>=11 && r-g>=4 && r-b>=3)red++
  if(r>=13 && g>=13 && b>=13)lights[i]++
}
NF!=720 {bad=1;exit}
(NR>=566 && NR<582)||(NR>=639 && NR<655)||(NR>=712 && NR<728) {
  line=""
  for(j=175;j<=274;j+=4) {
    b=8*white($j)+4*white($(j+1))+2*white($(j+2))+white($(j+3))
    line=line substr(hex,b+1,1)
  }
  timers=timers line
}
(NR>=824 && NR<=856)||(NR>=881 && NR<=913) {
  slot=(NR>870)?2:0
  for(j=110;j<=334;j+=2)funds(slot,$j)
  for(j=407;j<=635;j+=2)funds(slot+1,$j)
}
NR==1+6*row && row<214 {
  line=""
  for(i=1;i<=720;i+=6) line=line code($i)
  row++
  printf "%s",line
}
END{if(bad || row!=214 || NR!=1280)print "!";else printf " %s %d.%d.%d.%d.%d",timers,red,lights[0],lights[1],lights[2],lights[3]}')
if ! ingame; then echo BACKGROUND; exit 0; fi
clock=NONE
file=/data/local/tmp/wos-t10-v1/deadlines
if [ -f "$file" ]; then
 clock=$(head -c 100 "$file")
 case "$clock" in ""|*[!0-9.]*) clock=INVALID;; esac
fi
printf 'P 720 1280 %s %s_%s E\n' "$stamp" "$pixels" "$clock"
