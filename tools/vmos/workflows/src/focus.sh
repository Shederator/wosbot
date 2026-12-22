# 09 Verify the foreground before any tap
if dumpsys window | grep -E 'mCurrentFocus.*com[.]gof[.]global/' >/dev/null; then
  echo READY "$(date +%s)"
else
  echo BACKGROUND
fi
