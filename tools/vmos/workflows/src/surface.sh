# Classify the exact active surface before an optional launcher-only start.
actual=$(dumpsys window 2>/dev/null | awk '/mCurrentFocus=/ && owner=="" {for(i=1;i<=NF;i++)if(index($i,"/")){split($i,p,"/");owner=p[1];break}}END{print owner}')
home=$(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1 | cut -d / -f1)
case "$actual" in
 com.gof.global) echo GAME ;;
 ''|*/*) echo STOP ;;
 *) if [ -n "$home" ] && [ "$actual" = "$home" ]; then echo HOME; else echo STOP;fi ;;
esac
