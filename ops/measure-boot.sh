#!/bin/sh
# Mede o tempo de boot e a memória (RSS) do jar, para preencher números reais no README.
#
# Uso:  sh ops/measure-boot.sh [orbnoc.jar] [rodadas]      (padrão: target/orbnoc.jar, 5 rodadas)
# O app precisa das mesmas variáveis de ambiente de sempre (DATABASE_URL, JWT_SECRET, ...); suba um
# PostgreSQL antes. Use o MESMO hardware e JAVA_OPTS ao comparar versões. Linux (usa /proc).
# Saída: uma linha por rodada e a mediana de cada métrica.
set -eu

JAR=${1:-target/orbnoc.jar}
RUNS=${2:-5}
PORT=${PORT:-8080}
[ -f "$JAR" ] || { echo "jar não encontrado: $JAR" >&2; exit 2; }
[ -r /proc/self/status ] || { echo "precisa de /proc (Linux)" >&2; exit 2; }

now_ms() { echo $(( $(date +%s%N) / 1000000 )); }
median() { sort -n | awk '{ v[NR]=$1 } END { print (NR%2 ? v[(NR+1)/2] : int((v[NR/2]+v[NR/2+1])/2)) }'; }

boots=$(mktemp); rss=$(mktemp)
trap 'rm -f "$boots" "$rss"; [ -z "${PID:-}" ] || kill "$PID" 2>/dev/null || true' EXIT INT TERM

i=1
while [ "$i" -le "$RUNS" ]; do
  start=$(now_ms)
  # shellcheck disable=SC2086
  java ${JAVA_OPTS:-} -jar "$JAR" >/dev/null 2>&1 &
  PID=$!
  ok=0
  for _ in $(seq 1 300); do
    if curl -fsS "http://localhost:$PORT/health/live" >/dev/null 2>&1; then ok=1; break; fi
    kill -0 "$PID" 2>/dev/null || break
    sleep 0.2
  done
  [ "$ok" = 1 ] || { echo "rodada $i: o app não subiu" >&2; exit 1; }
  boot=$(( $(now_ms) - start ))
  sleep 3 # deixa o app assentar antes de medir a memória
  kb=$(awk '/VmRSS/ { print $2 }' "/proc/$PID/status")
  echo "rodada $i: boot ${boot} ms, RSS $(( kb / 1024 )) MiB"
  echo "$boot" >> "$boots"; echo $(( kb / 1024 )) >> "$rss"
  kill "$PID"; wait "$PID" 2>/dev/null || true; PID=
  i=$((i + 1))
done
echo "mediana: boot $(median < "$boots") ms, RSS $(median < "$rss") MiB (${RUNS} rodadas)"
