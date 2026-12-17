#!/usr/bin/env bash
# Hämtar VLC för Windows och lägger libvlc + insticksmoduler där datorversionen packar in dem
# (desktop/resources/windows/vlc). Används av release.yml och test.yml.
set -euo pipefail
v="${VLC_VERSION:-3.0.21}"
tmp="${RUNNER_TEMP:-/tmp}/vlc-dl"
rm -rf "$tmp" && mkdir -p "$tmp"
curl -sSfL -o "$tmp/vlc.zip" "https://download.videolan.org/pub/videolan/vlc/$v/win64/vlc-$v-win64.zip"
unzip -q "$tmp/vlc.zip" -d "$tmp"
src="$tmp/vlc-$v"
dst=desktop/resources/windows/vlc
rm -rf "$dst" && mkdir -p "$dst"
cp "$src/libvlc.dll" "$src/libvlccore.dll" "$dst/"
cp -r "$src/plugins" "$dst/"
# Skal, visualiseringar och skript behövs inte för att spela strömmar.
rm -rf "$dst/plugins/gui" "$dst/plugins/visualization" "$dst/plugins/video_splitter" "$dst/plugins/lua"
du -sh "$dst"
