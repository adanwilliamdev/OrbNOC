#!/bin/sh
# Cópia cifrada dos dumps para fora do servidor (rclone crypt).
#   offsite.sh           envia o que falta e aplica a retenção remota
#   offsite.sh restore   baixa e decifra tudo para RESTORE_DIR (padrão: /restore)
#
#   BACKUP_REMOTE               destino rclone, ex.: offsite:meu-bucket/orbnoc
#   BACKUP_ENCRYPTION_PASSWORD  senha da cifra. Guarde-a FORA do servidor: sem ela não há restauração.
#   BACKUP_OFFSITE_KEEP_DAYS    retenção remota em dias (padrão: 30)
set -eu

: "${BACKUP_REMOTE:?defina BACKUP_REMOTE}"
: "${BACKUP_ENCRYPTION_PASSWORD:?defina BACKUP_ENCRYPTION_PASSWORD}"
BACKUP_DIR="${BACKUP_DIR:-/backups}"
KEEP_DAYS="${BACKUP_OFFSITE_KEEP_DAYS:-30}"
case "$KEEP_DAYS" in
  ''|*[!0-9]*) echo "offsite: BACKUP_OFFSITE_KEEP_DAYS inválido: $KEEP_DAYS" >&2; exit 2 ;;
esac

export RCLONE_CONFIG_CRYPT_TYPE=crypt
export RCLONE_CONFIG_CRYPT_REMOTE="$BACKUP_REMOTE"
RCLONE_CONFIG_CRYPT_PASSWORD="$(printf '%s' "$BACKUP_ENCRYPTION_PASSWORD" | rclone obscure -)"
export RCLONE_CONFIG_CRYPT_PASSWORD

if [ "${1:-}" = "restore" ]; then
  exec rclone copy crypt: "${RESTORE_DIR:-/restore}" --include 'orbnoc-*.dump'
fi

rclone copy "$BACKUP_DIR" crypt: --include 'orbnoc-*.dump' --max-depth 1

# Só apaga cópias antigas se há um dump recente: com o backup parado, as cópias remotas ficam.
if [ -n "$(find "$BACKUP_DIR" -maxdepth 1 -name 'orbnoc-*.dump' -mtime -2)" ]; then
  rclone delete crypt: --include 'orbnoc-*.dump' --min-age "${KEEP_DAYS}d"
else
  echo "offsite: AVISO, nenhum dump local recente; retenção remota não aplicada" >&2
fi
echo "offsite: ok"
