#!/usr/bin/env bash
# Teste em emulador: abre o app publicado, confere as telas e apaga lixo de verdade.
set -eu
PKG=com.acelerador.android
EXACT=0
fail() {
    echo "::error::$1"
    echo "::error::tela: $(dump | grep -o 'text="[^"]\+"' | head -25 | tr '\n' ' ' | cut -c1-1500)"
    echo "::error::foco: $(adb shell dumpsys window | grep -m2 -E 'mCurrentFocus|mFocusedApp' | tr '\n' ' ')"
    echo "::error::dump: $(adb shell uiautomator dump /data/local/tmp/ui.xml 2>&1 | head -3 | tr '\n' ' ')"
    echo "::error::crash: $(adb logcat -d -b crash | tail -40 | tr '\n' '|' | cut -c1-3000)"
    exit 1
}
rawdump() { for _ in 1 2 3 4 5; do adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1 && break; sleep 2; done; adb shell cat /data/local/tmp/ui.xml; }
dump() { # dispensa o aviso "não está respondendo" quando é de outro app do emulador
    local x xy
    for _ in 1 2 3 4 5; do
        x=$(rawdump)
        case "$x" in
            *"Acelerador isn"*responding*) break ;;
            *"t responding"*)
                xy=$(printf '%s' "$x" | grep -o '<node[^>]*text="Wait"[^>]*>' | grep -o 'bounds="[^"]*"' | tr -c '0-9\n' ' ' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}')
                adb shell input tap $xy >/dev/null; sleep 3 ;;
            *) break ;;
        esac
    done
    printf '%s' "$x"
}
wait_text() { for _ in $(seq 30); do dump | grep -qF "$1" && return 0; sleep 2; done; fail "texto não apareceu: $1"; }
tap() { # toca no texto, rolando a tela se preciso
    for _ in $(seq 12); do
        xy=$(dump | python3 -c '
import re,sys
for n in re.findall(r"<node[^>]*>", sys.stdin.read()):
    t=re.search(r" text=\"([^\"]*)\"",n); b=re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",n)
    if t and b and (sys.argv[1]==t[1] if sys.argv[2]=="1" else sys.argv[1] in t[1]):
        x1,y1,x2,y2=map(int,b.groups())
        if y2-y1>30 and y2<int(sys.argv[3])*0.94: print((x1+x2)//2,(y1+y2)//2); break
' "$1" "$EXACT" "$H")
        [ -n "$xy" ] && { adb shell input tap $xy; return 0; }
        adb shell input swipe 300 $((H*7/10)) 300 $((H*4/10)) 500; sleep 1
    done
    fail "não achei para tocar: $1"
}
H=$(adb shell wm size | tail -1 | tr -d "\r" | sed "s/.*x//")
adb shell settings put global hide_error_dialogs 1
adb install -r Acelerador.apk
adb shell appops set --uid $PKG MANAGE_EXTERNAL_STORAGE allow
adb shell pm grant $PKG android.permission.PACKAGE_USAGE_STATS || true
adb shell appops set --uid $PKG GET_USAGE_STATS allow || true
adb shell appops set $PKG GET_USAGE_STATS allow
echo "::notice::$(adb shell appops get $PKG | tr "\n" " " | cut -c1-600)"
adb shell pm grant $PKG android.permission.WRITE_SECURE_SETTINGS
adb shell settings put global window_animation_scale 1
adb shell 'mkdir -p /sdcard/DCIM/.thumbnails /sdcard/Privado /sdcard/Documents && echo x >/sdcard/DCIM/.thumbnails/1.jpg && : >/sdcard/Privado/.nomedia && echo x >/sdcard/Documents/tese.bak'
adb shell am start -W -n $PKG/.MainActivity
wait_text "Estado do aparelho"; wait_text "O que mais ajuda agora"
tap "TURBO AGORA"; wait_text "livres"
tap "0.5x  (r"; sleep 2
[ "$(adb shell settings get global window_animation_scale | tr -d '\r')" = 0.5 ] || fail "animação não mudou"
tap "Desfazer ajustes"; sleep 2
[ "$(adb shell settings get global window_animation_scale | tr -d '\r' | cut -c1)" = 1 ] || fail "desfazer não funcionou"
tap "Ver apps sem uso"; wait_text "Apps esquecidos"; sleep 3
adb shell input keyevent BACK; sleep 1
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity
tap "Procurar lixo"; wait_text "Miniaturas"
tap " itens ("; wait_text "não pode ser desfeito"
EXACT=1; tap "$(dump | grep -o 'text="A[Pp][Aa][Gg][Aa][Rr]"' | tail -1 | cut -d'"' -f2)"; EXACT=0
wait_text "itens apagados"
adb shell ls /sdcard/DCIM/.thumbnails/1.jpg >/dev/null 2>&1 && fail "miniatura não foi apagada"
adb shell ls /sdcard/Privado/.nomedia /sdcard/Documents/tese.bak >/dev/null || fail "apagou arquivo pessoal"
adb shell pidof $PKG >/dev/null || fail "app fechou sozinho"
[ -z "$(adb logcat -d -b crash | grep "$PKG")" ] || fail "houve crash"
echo "::notice::Teste em emulador OK"
