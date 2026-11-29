#!/usr/bin/env bash
set -euo pipefail

mkdir -p bin resultados

echo "[1/2] Compilando..."
javac -encoding UTF-8 -cp "lib/jocl-2.0.4.jar" -d bin src/*.java

echo
echo "[2/2] Executando benchmark..."
java -cp "bin:lib/jocl-2.0.4.jar" Main "$@"

echo
echo "Concluído. Veja a pasta de saída escolhida (padrão: resultados)."
