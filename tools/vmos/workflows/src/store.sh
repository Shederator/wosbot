# VMOS queue file, private to the Android shell. Only numbers leave the game frame.
write_clock() {
 umask 077
 dir=/data/local/tmp/wos-t10-v1
 if [ -L "$dir" ]; then echo BAD_DIRECTORY;return;fi
 if [ ! -d "$dir" ]; then mkdir -m 700 "$dir" || { echo NO_DIRECTORY;return; };fi
 cd "$dir" || { echo NO_DIRECTORY;return; }
 (
 flock -n 9 || { echo CLOCK_BUSY;exit; }
 cur=NONE
 if [ -L deadlines ];then echo BAD_FILE;exit;fi
 if [ -f deadlines ];then cur=$(cat deadlines);fi
 [ "$cur" = "$2" ] || { echo CLOCK_CHANGED;exit; }
 now=$(date +%s)
 echo "$1" | awk -F '[.]' -v now="$now" '
   NR!=1 || NF!=7 || $0 !~ /^[1-9][0-9.]+$/ || length($1)!=10 || $1>now+2 || now-$1>90 {exit 1}
   {for(i=2;i<8;i+=2) if(length($i)!=10 || $i !~ /^[1-9]/ || $i>$1+86400 || $i<$1-86400 ||
     $(i+1) !~ /^[1-9][0-9][0-9]?$/ || $(i+1)<60 || $(i+1)>240)exit 1}
 ' || { echo BAD_CLOCK;exit; }
 temp=$(mktemp ./next.XXXXXX) || { echo NO_FILE;exit; }
 printf '%s\n' "$1" > "$temp" && mv -f "$temp" deadlines && [ "$(cat deadlines)" = "$1" ] && echo "SAVED $1" || echo WRITE_FAILED
 ) 9>>clock.lock
}
