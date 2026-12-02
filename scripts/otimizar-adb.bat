@echo off
REM Otimizacao maxima via ADB (celular no cabo USB com "Depuracao USB" ligada).
set PKG=com.acelerador.android
adb devices
adb shell pm grant %PKG% android.permission.WRITE_SECURE_SETTINGS
adb shell settings put global window_animation_scale 0.5
adb shell settings put global transition_animation_scale 0.5
adb shell settings put global animator_duration_scale 0.5
adb shell pm trim-caches 999G
adb shell sm fstrim
echo Recompilando todos os apps para velocidade (pode levar 5-20 min)...
adb shell pm compile -a -m speed-profile -f
adb shell cmd package bg-dexopt-job
echo Pronto! Reinicie o celular.
pause
