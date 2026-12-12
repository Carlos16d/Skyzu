#!/bin/sh
# Remove o que sobrou do Eden (so os codecs de video ficam) e os arquivos antigos de update que foram substituidos.
# Rode UMA VEZ, DEPOIS de extrair o zip:   sh limpar_eden.sh   (dentro da pasta do projeto, onde esta este arquivo)
# Nada e apagado de verdade: os arquivos vao para /sdcard/Download/files/eden_removido/
cd "$(dirname "$0")" || exit 1
EDEN=app/src/main/cpp/skyline/video_core/eden
BK=${BK:-/sdcard/Download/files/eden_removido}
[ -d "$EDEN" ] || { echo "Pasta $EDEN nao encontrada. Rode dentro da pasta do projeto."; exit 1; }
[ -f eden_keep.txt ] || { echo "eden_keep.txt nao encontrado (veio no zip)."; exit 1; }
mkdir -p "$BK"

moved=0
find "$EDEN" -type f | while read -r f; do
  rel="${f#$EDEN/}"
  if ! grep -qxF "$rel" eden_keep.txt; then
    mkdir -p "$BK/$(dirname "$rel")"
    mv "$f" "$BK/$rel"
  fi
done
find "$EDEN" -type d -empty -delete 2>/dev/null

for f in \
  app/src/main/cpp/skyline/vfs/eden_bridges.h \
  app/src/main/cpp/skyline/vfs/bktr.h \
  app/src/main/cpp/skyline/vfs/bktr_tree.h \
  app/src/main/cpp/skyline/vfs/nca_organizer.h \
  app/src/main/cpp/skyline/vfs/registered_cache.h \
  app/src/main/cpp/skyline/vfs/registered_cache.cpp \
  app/src/main/cpp/skyline/crypto/title_key_generator.h \
  app/src/main/cpp/skyline/crypto/title_key_generator.cpp
do
  [ -f "$f" ] && mv "$f" "$BK/$(basename "$f")"
done

echo "Arquivos do Eden que ficaram: $(find "$EDEN" -type f | wc -l) (deve ser 67)"
echo "O que foi removido esta em $BK"
