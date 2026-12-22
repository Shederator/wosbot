# A read-only post-run check. Query the WOS package, limit event history to
# the last four minutes and retain only timestamps and known event names.
stamp=$(date +%s)
awkft='
 BEGIN{n=0}
 $1 ~ /^[0-9]+[.][0-9]+$/ && $1>=start && $1<=finish &&
   /com[.]gof[.]global([, \/:]|$)/ {
    if(match($0, /am_(proc_start|proc_died|crash|anr|kill|finish_activity|destroy_activity|stop_activity|pause_activity|resume_activity|on_resume_called|on_paused_called|on_stop_called|on_destroy_called):/)){
      event=substr($0,RSTART,RLENGTH-1)
      if(++n<=24)printf "event %s %s\n",$1,event
    }
 }'
logcat -b events -v epoch -d -t 1600 am_proc_start:I am_proc_died:I am_crash:I am_anr:I am_kill:I am_finish_activity:I am_destroy_activity:I am_stop_activity:I am_pause_activity:I am_resume_activity:I am_on_resume_called:I am_on_paused_called:I am_on_stop_called:I am_on_destroy_called:I '*:S' 2>/dev/null | awk -v start="$((stamp-240))" -v finish="$stamp" "$awkft"
dumpsys activity exit-info com.gof.global 2>/dev/null | awk '
 /ApplicationExitInfo #[0-9]+:/ {a="";next}
 /timestamp=/ {for(i=1;i<=NF;i++)if($i~/^timestamp=[0-9-]+$/ && $(i+1)~/^[0-9:.]+$/) a=substr($i,11)" "$(i+1)}
 /process=com[.]gof[.]global / && a!="" && !shown {
   reason="unknown";status="unknown"
   for(i=1;i<=NF;i++){
     if($i~/^reason=[0-9]+$/)reason=substr($i,8)
     if($i~/^status=[0-9]+$/)status=substr($i,8)
   }
   print "exit",a,reason,status;shown=1
 }
'
date "+checked %s %z"
