finish(){ echo "$1"; exit 0; }
set -o pipefail || finish STOP_SHELL
@OWNER@
guard(){
 geometry || return 1
 w=$(owner) || return 1
 p=$(pidof com.gof.global) || return 1
 case "$p" in ""|*[!0-9]*) return 1;; esac
 echo "$w $p"
}
scan(){
 screencap | { od -An -v -tx4 -w2880 -N 1324800 && wc -c; } | awk '
@SCAN@'
}
now(){ awk '{print int($1*1000)}' /proc/uptime; }
same(){ g=$(guard) && [ "$win" = "$g" ] || finish STOP_WINDOW; }
win=$(guard) || finish STOP_WINDOW
a=$(scan) || finish STOP_CAPTURE
case "$a" in LEGEND\ *|INFANTRY\ *) ;; *) finish "$a";; esac
sleep 1 || finish STOP_CLOCK
same
t=$(now) || finish STOP_CLOCK
b=$(scan) || finish STOP_CAPTURE
echo "$a
$b" | awk 'NR==1 && NF==20{for(i=1;i<=20;i++)p[i]=$i;next}
NR==2 && NF==20 && $1==p[1] && $2==p[2] && $3==p[3]{
 for(i=4;i<=20;i++)if(i!=7 && ($i-p[i]>9 || p[i]-$i>9))exit 1
 ok=1}
END{if(!ok || NR!=2)exit 1}' || finish STOP_UNSTABLE
same
u=$(now) || finish STOP_CLOCK
[ "$u" -gt "$t" ] && [ "$((u-t))" -le 1500 ] || finish STOP_TIME
set -- $b
finish "CHECK_ONLY $1 $2 $3"
