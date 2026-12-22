# The game may quit while a card is waiting. Recheck immediately before input.
stamp='${frameAt}'
x='${x}'
y='${y}'
for n in "$stamp" "$x" "$y";do
 case "$n" in ''|*[!0-9]*) echo INVALID;exit 0;; esac
done
case "$stamp" in ??????????) ;; *) echo INVALID;exit 0;; esac
case "$x:$y" in ????*:*|*:?????*) echo INVALID;exit 0;; esac
if [ "$x" -lt 5 ] || [ "$x" -gt 715 ] || [ "$y" -lt 5 ] || [ "$y" -gt 1275 ]; then echo BOUNDS;exit 0;fi
if [ "$(wm size)" != "Physical size: 720x1280" ];then echo DIMENSIONS;exit 0;fi
if ! dumpsys window | grep -E 'mCurrentFocus.*com[.]gof[.]global/' >/dev/null;then echo NOT_FOREGROUND;exit 0;fi
now=$(date +%s)
if [ "$now" -lt "$stamp" ] || [ "$((now-stamp))" -gt 5 ];then echo STALE;exit 0;fi
input tap "$x" "$y" && echo SENT
