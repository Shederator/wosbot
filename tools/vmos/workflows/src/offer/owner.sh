owner() {
  dumpsys window | awk '
  function closewin(){if(w && flags!=1)bad=1}
  /^[[:space:]]*mCurrentFocus=/ {n++; focus=$0}
  /^[[:space:]]*Window #[0-9]+[[:space:]]/ && $3 !~ /^Window[{]/ {bad=1}
  !w && /mHasSurface=/ {bad=1}
  /^[[:space:]]*Window #[0-9]+ Window[{]/ {
    closewin(); w++; flags=0; id=$3
    sub(/^Window[{]/,"",id)
    game=(NF==5 && $4=="u0" && $5 ~ /^com[.]gof[.]global\/[a-zA-Z0-9_.$]+[}]:$/)
    systemwin=($5=="StatusBar}:" || $5=="com.android.systemui.wallpapers.ImageWallpaper}:")
    component=substr($5,1,length($5)-2)
  }
  w && /mHasSurface=/ {
    flags++
    if($0 ~ /mHasSurface=true([[:space:]]|$)/){
      if(systemwin && /isReadyForDisplay[(][)]=false /)next
      surfaces++
      if(game && id ~ /^[0-9a-f]+$/){token=id; active=component}
    } else if($0 !~ /mHasSurface=false([[:space:]]|$)/)bad=1
  }
  END {
    closewin()
    sub(/^[[:space:]]*/,"",focus)
    if(!bad && n==1 && surfaces==1 && token!="" &&
       focus==("mCurrentFocus=Window{" token " u0 " active "}")) print token,active
    else exit 1
  }'
}
geometry() {
  wm size | awk 'NR==1 && $0=="Physical size: 720x1280"{ok=1}
    END{exit !(NR==1 && ok)}'
}
