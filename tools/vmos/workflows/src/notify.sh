# Only the seven timing numbers and a phone-scoped credential go to the receiver.
# The timing file and authorization header are private to the Android shell.
if [ '@RECEIVER_IP@' = 'disabled' ]; then echo LOCAL_ONLY;exit 0;fi
cd /data/local/tmp/wos-t10-v1 || exit 1
test -f deadlines && test ! -L deadlines && test -f receiver.auth && test ! -L receiver.auth || { echo NO_AUTH; exit 1; }
case "$(cat deadlines)" in ''|*[!0-9.]*) echo INVALID; exit 1;; esac
reply=$(curl -q --silent --proto '=https' --noproxy '*' --tlsv1.2 --connect-timeout 5 --max-time 16 \
 -H @receiver.auth -H 'Content-Type: text/plain' --data-binary @deadlines \
 -w ':%{http_code}' 'https://@RECEIVER_IP@/v1/wos/t10')
rc=$?
if [ "$rc" -ne 0 ]; then echo "HTTPS_ERROR_$rc"; exit 0;fi
case "$reply" in
  *'"status":"verified"'*:200|*'"status":"duplicate","result":"verified"'*:200) echo VERIFIED_SCHEDULE;;
  *'"status":"recorded"'*:200|*'"status":"duplicate","result":"recorded"'*:200) echo SAVED_ONLY;;
  *:401) echo BAD_AUTH;;
  *:422) echo STALE_OR_INVALID;;
  *) echo UNVERIFIED;;
esac
