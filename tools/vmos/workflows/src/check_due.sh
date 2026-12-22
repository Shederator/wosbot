# No game access, network or input. One wait stays within a 30-second ADB card.
file=/data/local/tmp/wos-t10-v1/deadlines
if [ ! -f "$file" ] || [ -L "$file" ]; then echo NO_CLOCK;exit 0;fi
margin() {
 awk -F '[.]' -v now="$(date +%s)" -v camps="SUPPORTED" '
 NR!=1 || NF!=7 || $0 !~ /^[0-9.]+$/ || length($1)!=10 || $1>now+2 || now-$1>5400 {bad=1;exit}
 {
  for (i=2;i<=6;i+=2){
   if(length($i)!=10 || $i>$1+86400 || $i<$1-86400 || $(i+1) !~ /^[1-9][0-9][0-9]?$/ || $(i+1)<60 || $(i+1)>240){bad=1;exit}
   if(substr(camps,i/2,1)!="1")continue
   t=$i+$(i+1)
   if(!at || t<at)at=t
  }
 }
 END{if(!bad && at)print int(at-now);else print "INVALID"}' "$file"
}
left=$(margin)
case "$left" in INVALID|'') echo STALE_OR_BAD_CLOCK;exit 0;; esac
if [ "$left" -gt 69 ]; then echo NOT_DUE; exit 0;fi
if [ "$left" -gt 0 ];then
 [ "$left" -le 23 ] || left=23
 sleep "$left"
 left=$(margin)
fi
case "$left" in INVALID|'') echo CLOCK_CHANGED;exit 0;; esac
if [ "$left" -le 0 ]; then echo DUE;else echo WAIT;fi
