#!/bin/sh
# USO (na pasta AndroidIDEProjects):
#   sh strato/capturar_erro.sh          -> compila TODO o C++ sem parar no 1o erro (ninja -k 0) e lista TODOS os erros
#   sh strato/capturar_erro.sh gradle   -> roda o gradlew assembleMainlineDebug normal (mostra so as linhas de erro)
# O log completo fica em /sdcard/Download/files/build.log
cd "$(dirname "$0")" || exit 1
mkdir -p /sdcard/Download/files
LOG=/sdcard/Download/files/build.log

if [ "$1" = "gradle" ]; then
  ./gradlew assembleMainlineDebug --console=plain > "$LOG" 2>&1
  echo "gradlew terminou com codigo: $?"
else
  NINJA=/data/user/0/com.tom.rv2ide/files/home/android-sdk/cmake/4.1.2/bin/ninja
  BUILD=$(ls -d app/.cxx/Debug/*/arm64-v8a 2>/dev/null | head -1)
  if [ -z "$BUILD" ]; then
    echo "Pasta app/.cxx/Debug/*/arm64-v8a nao existe. Rode antes: sh strato/capturar_erro.sh gradle"
    exit 1
  fi
  echo "ninja em: $BUILD (pode demorar; nao para no primeiro erro)"
  "$NINJA" -k 0 -C "$BUILD" file_redirect_hook gsl_alloc_hook hook_impl main_hook skyline > "$LOG" 2>&1
  echo "ninja terminou com codigo: $?"
fi

echo "=== arquivos que falharam ==="
grep "FAILED:" "$LOG" | sed 's/.*FAILED: //' | sort -u | head -60
echo "=== erros (sem repetir) ==="
grep -E "error:|fatal error:|undefined (reference|symbol)|What went wrong|BUILD (SUCCESSFUL|FAILED)" "$LOG" \
  | sed 's#.*/strato/app/##' | sort -u | head -80
