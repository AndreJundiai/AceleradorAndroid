#!/usr/bin/env bash
# Otimização máxima via ADB (celular no cabo USB com "Depuração USB" ligada).
# Uso: ./otimizar-adb.sh
set -u
PKG=com.acelerador.android

echo "== Aparelho conectado =="
adb devices

echo "== Liberando ajustes de animação no app Acelerador =="
adb shell pm grant $PKG android.permission.WRITE_SECURE_SETTINGS || echo "(instale o Acelerador antes)"

echo "== Animações 0.5x =="
adb shell settings put global window_animation_scale 0.5
adb shell settings put global transition_animation_scale 0.5
adb shell settings put global animator_duration_scale 0.5

echo "== Limpando o cache de todos os apps =="
adb shell pm trim-caches 999G

echo "== Desfragmentando o armazenamento (TRIM) =="
adb shell sm fstrim 2>/dev/null || echo "(não suportado neste aparelho)"

echo "== Recompilando todos os apps para velocidade (pode levar 5-20 min) =="
adb shell pm compile -a -m speed-profile -f
adb shell cmd package bg-dexopt-job

echo "Pronto! Reinicie o celular."
