input tap "$2" "$3" || finish TAP_FAILED
sleep 1 || finish STOP_CLOCK
for pass in 1 2; do
 same
 post=$(scan) || finish POST_CAPTURE_FAILED
 same
 [ "$post" = ABSENT ] || finish POST_UNCONFIRMED
 if [ "$pass" = 1 ]; then sleep 0.5 || finish STOP_CLOCK; fi
done
finish "OFFER_GONE $1"
