#!/usr/bin/env bash
# Publica a N-ésima captura do emulador como anotações, para conferir a tela sem baixar artefatos.
f=$(ls tela-*.png 2>/dev/null | sed -n "$1p"); [ -n "$f" ] || exit 0
convert "$f" -resize 340x -quality 40 t.jpg && base64 -w0 t.jpg | fold -w 3900 | awk -v f="$f" '{printf "::notice::IMG|%s|%02d|%s\n", f, NR, $0}'
