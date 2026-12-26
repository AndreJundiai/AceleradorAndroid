#!/usr/bin/env bash
# Teste em emulador com o APK final. Uso: smoke-test.sh diag | files
set -eu
MODE=$1   # diag, guided ou files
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
pos() { # centro do texto, só se estiver inteiro e tocável
    dump | python3 -c '
import re,sys
for n in re.findall(r"<node[^>]*>", sys.stdin.read()):
    t=re.search(r" text=\"([^\"]*)\"",n); b=re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",n)
    if t and b and (sys.argv[1]==t[1] if sys.argv[2]=="1" else sys.argv[1] in t[1]):
        x1,y1,x2,y2=map(int,b.groups())
        if y2-y1>30 and y2<int(sys.argv[3])*0.94: print((x1+x2)//2,(y1+y2)//2); break
' "$1" "$EXACT" "${LIMIT:-$H}"
}
tap() { # toca no texto, descendo a lista se preciso
    for _ in $(seq 30); do
        xy=$(pos "$1")
        [ -n "$xy" ] && { adb shell input tap $xy; return 0; }
        adb shell input swipe 300 $((H*7/10)) 300 $((H*4/10)) 500; sleep 1
    done
    fail "não achei para tocar: $1"
}
find_up() { # olha um pouco abaixo e depois sobe
    for _ in 1 2 3; do [ -n "$(pos "$1")" ] && return 0; adb shell input swipe 300 $((H*6/10)) 300 $((H*4/10)) 400; sleep 1; done
    for _ in $(seq 18); do [ -n "$(pos "$1")" ] && return 0; adb shell input swipe 300 $((H*3/10)) 300 $((H*6/10)) 400; sleep 1; done
    fail "não achei subindo a lista: $1"
}
H=$(adb shell wm size | tail -1 | tr -d "\r" | sed "s/.*x//")
note() { echo "::notice::$(printf '%s' "$1" | tr '\n' ' ' | cut -c1-3500)"; }
top() { for _ in $(seq 14); do adb shell input swipe 300 $((H*3/10)) 300 $((H*8/10)) 100; done; sleep 1; }
shot() { adb exec-out screencap -p > "tela-$1.png"; }
nav() { LIMIT=$((H*2)); EXACT=1; tap "$1"; EXACT=0; LIMIT=""; sleep 1; }
history() { adb shell 'cat $(ls -t /data/data/com.acelerador.android/files/historico/*.json | head -1)'; }

adb shell settings put global hide_error_dialogs 1
adb install -r Acelerador.apk
adb root >/dev/null; sleep 3; adb wait-for-device
if [ "$MODE" = files ]; then adb shell appops set --uid $PKG MANAGE_EXTERNAL_STORAGE allow; adb shell pm grant $PKG android.permission.PACKAGE_USAGE_STATS || true
    adb shell appops set --uid $PKG GET_USAGE_STATS allow; adb shell appops set $PKG GET_USAGE_STATS allow; fi
adb shell am start -W -n $PKG/.MainActivity
wait_text "Testes automáticos"

if [ "$MODE" = diag ]; then
    # Valores conhecidos no emulador, para conferir que o app lê o sistema de verdade.
    adb emu power health good >/dev/null; adb shell dumpsys battery set temp 437; adb shell dumpsys battery set level 80
    adb shell cmd thermalservice override-status 3
    adb shell am crash $PKG; sleep 3; adb logcat -b crash -c   # falha proposital, para o app encontrar depois
    adb shell am start -W -n $PKG/.MainActivity; wait_text "Testes automáticos"
    tap "Fazer diagnóstico"; sleep 5
    for _ in $(seq 60); do dump | grep -qF "Diagnóstico concluído" && break; sleep 4; done
    wait_text "Diagnóstico concluído"; sleep 2
    shot diag
    history > h.json
    python3 - "$(adb shell cat /proc/meminfo | awk '/MemTotal/{print $2}')" <<'PY' || fail "diagnóstico inválido"
import json,sys
r={x["id"]:x for x in json.load(open("h.json"))["results"]}
assert "0,00 GHz" not in r["cpu_info"]["value"], r["cpu_info"]
print("::notice::"+"~".join(k+" | "+x["status"]+" | "+x["value"] for k,x in r.items()))
ids="ram ram_test disk_space disk_write disk_read disk_integrity bat_temp bat_volt bat_health bat_cycles thermal cpu_info cpu_speed exits".split()
assert not [i for i in ids if i not in r], "faltam itens"
assert r["bat_temp"]["value"]=="43,7 °C" and r["bat_temp"]["status"]=="WARN", r["bat_temp"]
assert r["thermal"]["value"]=="Severo" and r["thermal"]["status"]=="PROBLEM", r["thermal"]
assert r["exits"]["value"].startswith("1 erros") and r["exits"]["status"]=="WARN", r["exits"]
gb=int(sys.argv[1])/1048576
assert abs(float(r["ram"]["value"].split(" de ")[1].split(" ")[0].replace(",","."))-gb)<0.05, (r["ram"],gb)
assert r["ram_test"]["status"]=="OK" and r["disk_integrity"]["status"]=="OK"
assert r["disk_write"]["metric"]>0 and r["disk_read"]["metric"]>0 and r["cpu_speed"]["metric"]>0
PY
    [ -z "$(adb shell ls /data/data/$PKG/files | grep teste-disco || true)" ] || fail "arquivo de teste ficou no disco"
    # Cancelar no meio.
    top; tap "Fazer diagnóstico"; sleep 1; tap "Cancelar"; wait_text "Teste cancelado"
    [ -z "$(adb shell ls /data/data/$PKG/files | grep teste-disco || true)" ] || fail "cancelar deixou arquivo"
    nav "Histórico"; wait_text "Guarda os 50"; wait_text "Salvar relatório"; shot historico
elif [ "$MODE" = guided ]; then
    # Guiado: 3 respostas "não funcionou" viram Problema, 1 não.
    tap "Testar: Vibra" || true
    for i in 1 2 3; do EXACT=1; tap "Vibrar"; tap "Não funcionou"; EXACT=0; sleep 1
        if [ $i = 1 ]; then wait_text "Falhou 1 de 1"; fi; done
    wait_text "Falhou 3 vezes seguidas"; shot guiado; tap "Voltar"
    # Abre cada teste guiado disponível para garantir que nenhum derruba o app.
    for t in "Wi-Fi" "Microfone" "Alto-falante" "Toque"; do
        find_up "Testar: $t"; echo "$(date +%T) $t"; tap "Testar: $t"; wait_text "Como fazer"; adb shell input keyevent BACK; sleep 1
    done
    # Muda o valor do sensor no emulador e exige que o app perceba.
    for t in "Sensor de luz:light:500" "Girosc:gyroscope:2:2:2" "Acel:acceleration:5:5:5"; do
        name=${t%%:*}; rest=${t#*:}; sensor=${rest%%:*}
        adb emu sensor set $sensor 0 >/dev/null
        find_up "Testar: $name"; tap "Testar: $name"; wait_text "Nenhuma mudança"
        adb emu sensor set $sensor ${rest#*:} >/dev/null; wait_text "Mudança detectada pelo app"
        adb shell input keyevent BACK; sleep 1
    done
    tap "Testar: Toque"; EXACT=1; tap "Começar"; EXACT=0; sleep 1
    W=$(adb shell wm size | tail -1 | tr -d "\r" | sed 's/.*: //;s/x.*//')
    sleep 2; xy=$(pos "Got it"); if [ -n "$xy" ]; then adb shell input tap $xy; sleep 1; fi   # aviso do Android sobre tela cheia
    adb shell input swipe 8 $((H/2)) $((W/2)) $((H/2)) 300; sleep 1; dump | grep -q "Terminar (" || fail "gesto na borda saiu do teste de toque"
    for r in $(seq 0 10); do y=$(( (2*r+1)*H/22 )); adb shell input swipe 150 $y $((W-60)) $y 700; done
    # Só libera a resposta se todos os quadrados foram pintados.
    wait_text "Funcionou?"; EXACT=1; tap "Funcionou"; EXACT=0; wait_text "Você confirmou que funcionou"; shot toque
else
    adb shell 'mkdir -p /sdcard/DCIM/.thumbnails /sdcard/Privado /sdcard/Documents /sdcard/Movies /sdcard/Download
      echo x >/sdcard/DCIM/.thumbnails/1.jpg; : >/sdcard/Privado/.nomedia; echo x >/sdcard/Documents/tese.bak
      dd if=/dev/urandom of=/sdcard/Movies/a.bin bs=1048576 count=3; cp /sdcard/Movies/a.bin /sdcard/Download/b.bin' 2>/dev/null
    nav "Pesando"; wait_text "Mais usados"; sleep 5; shot apps
    note "apps: $(dump | grep -o 'text="[^"]\+"' | head -20)"
    tap "Cache"; sleep 1; EXACT=1; tap "Arquivos"; EXACT=0; tap "Procurar arquivos"; wait_text "Busca concluída"
    wait_text "Duplicados: 2"; dump | grep -q "tese.bak" && fail "listou arquivo pessoal"
    tap "Movies/a.bin"; sleep 1; tap "Download/b.bin"; sleep 1   # a segunda cópia não pode ser marcada
    top; wait_text "Revisar e apagar (1)"; shot arquivos
    tap "Revisar e apagar"; wait_text "Apagar 1 arquivos?"; wait_text "Movies/a.bin"
    EXACT=1; tap "Apagar"; EXACT=0; wait_text "1 arquivos apagados"
    note "resultado: $(dump | grep -o 'text="1 arquivos apagados[^"]*"')"
    adb shell ls /sdcard/Movies/a.bin >/dev/null 2>&1 && fail "não apagou o escolhido"
    adb shell ls /sdcard/Download/b.bin /sdcard/Privado/.nomedia /sdcard/Documents/tese.bak /sdcard/DCIM/.thumbnails/1.jpg >/dev/null || fail "apagou o que não foi escolhido"
    nav "Otimizar"; wait_text "Liberar espaço"
    tap "Limpar cache do Acelerador"; EXACT=1; tap "Apagar"; EXACT=0; wait_text "Cache do Acelerador"
    tap "Abrir armazenamento"; sleep 4; adb shell input keyevent BACK; wait_text "Depois da tela de armazenamento"; shot otimizar
    adb shell pm grant $PKG android.permission.WRITE_SECURE_SETTINGS; adb shell settings put global window_animation_scale 1
    nav "Pesando"; adb shell input keyevent HOME; sleep 1; adb shell am start -n $PKG/.MainActivity; sleep 2; nav "Otimizar"
    EXACT=1; tap "0.5x"; EXACT=0; sleep 2; [ "$(adb shell settings get global window_animation_scale | tr -d '\r')" = 0.5 ] || fail "animação não mudou"
    tap "Voltar ao que era"; sleep 2; [ "$(adb shell settings get global window_animation_scale | tr -d '\r' | cut -c1)" = 1 ] || fail "desfazer falhou"
fi
adb shell pidof $PKG >/dev/null || fail "app fechou sozinho"
[ -z "$(adb logcat -d -b crash | grep "$PKG")" ] || fail "houve crash"
echo "::notice::Teste $MODE OK"
