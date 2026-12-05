#!/bin/zsh
# Misura la fluidità sulla TV con una sequenza fissa di tasti. Uso: scripts/perf.sh IP:PORTA
ADB=/opt/homebrew/share/android-commandlinetools/platform-tools/adb; D=$1; P=com.iptvapp.tv
$ADB -s $D shell am force-stop $P; $ADB -s $D shell am start -W -n $P/.MainActivity | grep TotalTime; sleep 2
$ADB -s $D shell dumpsys gfxinfo $P reset >/dev/null
$ADB -s $D shell "for k in 20 20 20 22 22 22 20 20 21 19 19 19 19; do input keyevent \$k; sleep 0.7; done"
$ADB -s $D shell dumpsys gfxinfo $P framestats | awk -F, '/---PROFILEDATA---/{p=!p;next} p && $1=="0"{ n++; u=($14-$7)/1e6; r=($17-$15)/1e6; U+=u; R+=r; if(u>12)ju++; if(r>16)jr++ } END{printf "frame %d | UI medio %.1fms (lenti %d) | render medio %.1fms (lenti %d)\n",n,U/n,ju,R/n,jr}'
