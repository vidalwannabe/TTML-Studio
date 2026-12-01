#!/bin/bash
# Laboratório de movimento: grava no celular cada animação da tela inicial, acionada pelo adb (sem
# tocar na tela), e mede quadro a quadro quanto a imagem muda. Aponta animações quebradas:
#   SNAP   = a mudança acontece em 1 ou 2 quadros (trocou de uma vez, sem animação);
#   SALTO  = a animação anda, para e depois pula (um quadro concentra boa parte da mudança);
#   PARADA = a animação fica parada no meio por vários quadros e só depois termina.
# Também monta, para cada cena, uma folha com os quadros da animação (para conferir fantasmas,
# textos cortados e sobreposições, que a medida não pega).
# Precisa do app instalado (o mesmo código) e aberto na tela inicial, e do adb conectado.
# Uso: tools/motion-check/run.sh [ip:porta] [cena ...]
set -e
cd "$(dirname "$0")"
T="$(cd ../../../android-tools && pwd)"
A="$T/sdk/platform-tools/adb"
D="${1:-$(timeout 10 "$A" devices | awk '$2=="device"{print $1; exit}')}"; shift || true
# Pacote do app (na branch compose, o app instalado ao lado); PKG=... troca
P="${PKG:-com.vidal.ttmldownloader.compose}"
OUT="${TMPDIR:-/tmp}/ttml-motion-check"; rm -rf "$OUT"; mkdir -p "$OUT"
lab() { timeout 10 "$A" -s "$D" shell am broadcast -a "$P.MOTION_LAB" --es do "$1" ${2:+--es arg "$2"} >/dev/null; }
# Cena = nome e passos "comando[:argumento]@espera_ms"
SCENES=(
  "np_card|np_show@1200 np_next@1200 np_lyrics@1200 np_download@1200 np_hide@2600"
  "dock|progress@1500 report@1500 report_cat:TTML@1200 report_cat:LRC@1200 report_cat:none@1200 idle@1500"
  "selection|expand:0@1200 select:0@900 select:1@900 clear@1200 expand:0@1300"
  "chips|chip:ttml@1200 chip:word@1200 chip:ttml@1200 chip:word@1200 chip:with@1200 chip:all@1200"
  "sort|sort@1300 sort@1300"
  "download|expand:0@1300 expand:1@1300 select:0@1300 dl_start@1700 dl_finish@1900 idle@1500 expand:1@1300 expand:0@1300"
  "finish|progress@1500 dl_finish@1800 idle@1500"
  "sort_menu|sort_menu@900 sort_toggle@1000 sort_toggle@1000 sort_close@800"
  "groups|expand:0@1300 expand:0@1300"
  "scroll|scroll:500@1300 top@1500"
)
# Só as cenas pedidas (pelo nome), se houver
if [ $# -gt 0 ]; then
  pick=(); for s in "${SCENES[@]}"; do for w in "$@"; do [ "${s%%|*}" = "$w" ] && pick+=("$s"); done; done; SCENES=("${pick[@]}")
fi
timeout 15 "$A" -s "$D" shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$P/com.vidal.ttmldownloader.ui.main.MainActivity" >/dev/null; sleep 2
lab reset; sleep 1
for scene in "${SCENES[@]}"; do
  name="${scene%%|*}"; steps="${scene#*|}"
  echo "== $name"
  timeout 60 "$A" -s "$D" shell "rm -f /sdcard/mc_$name.mp4; screenrecord --size 540x1170 --bit-rate 12000000 --time-limit 30 /sdcard/mc_$name.mp4" & REC=$!
  sleep 1.5
  marks=""; t0=$(date +%s%3N)
  for step in $steps; do
    cmd="${step%@*}"; wait="${step#*@}"; c="${cmd%%:*}"; arg=""; [ "$cmd" != "$c" ] && arg="${cmd#*:}"
    marks="$marks $(( $(date +%s%3N) - t0 + 1500 )):$cmd"
    lab "$c" "$arg"; sleep "$(awk "BEGIN{print $wait/1000}")"
  done
  # screenrecord termina com SIGINT (fecha o arquivo direito)
  timeout 10 "$A" -s "$D" shell 'kill -INT $(pidof screenrecord) 2>/dev/null' || true; wait $REC 2>/dev/null || true; sleep 1
  timeout 60 "$A" -s "$D" pull "/sdcard/mc_$name.mp4" "$OUT/$name.mp4" >/dev/null; timeout 10 "$A" -s "$D" shell rm -f "/sdcard/mc_$name.mp4"
  # Diferença média entre quadros seguidos (tons de cinza, sem a barra de status)
  ffmpeg -v error -i "$OUT/$name.mp4" -vf "crop=iw:ih-60:0:60,scale=180:-1,format=gray,tblend=all_mode=difference,signalstats,metadata=print:key=lavfi.signalstats.YAVG:file=$OUT/$name.diff" -f null - 2>/dev/null
  python3 -I analyze.py "$OUT/$name.diff" "$OUT/$name.mp4" "$OUT/$name" "$marks"
done
lab reset
echo "Folhas e vídeos em $OUT"
