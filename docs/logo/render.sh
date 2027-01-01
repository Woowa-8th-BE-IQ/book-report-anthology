#!/bin/bash
# 쓰는 법: render.sh <html> <너비> <높이> <나올 png>  — 크롬으로 투명 바탕 PNG를 찍는다
CHROME="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
"$CHROME" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=1 \
  --default-background-color=00000000 --user-data-dir="$(dirname "$0")/profile" \
  --window-size="$2,$3" --screenshot="$4" "file://$1" >/dev/null 2>&1
