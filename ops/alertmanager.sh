#!/bin/sh
# Gera a configuração do Alertmanager a partir do ambiente (ele não lê variáveis no YAML) e o inicia.
# Defina ao menos um destino:
#   ALERT_TELEGRAM_BOT_TOKEN + ALERT_TELEGRAM_CHAT_ID, ALERT_SLACK_WEBHOOK_URL,
#   ALERT_DISCORD_WEBHOOK_URL ou ALERT_WEBHOOK_URL
set -eu
umask 077

config="${ALERTMANAGER_CONFIG:-/tmp/alertmanager.yml}"

# aspas simples do YAML: um ' é escrito como ''
q() { printf "'%s'" "$(printf '%s' "$1" | sed "s/'/''/g")"; }

{
  cat <<YAML
route:
  receiver: operador
  group_by: [alertname]
  group_wait: 30s
  group_interval: 5m
  repeat_interval: 4h
receivers:
  - name: operador
YAML
  if [ -n "${ALERT_TELEGRAM_BOT_TOKEN:-}" ] && [ -n "${ALERT_TELEGRAM_CHAT_ID:-}" ]; then
    case "$ALERT_TELEGRAM_CHAT_ID" in
      *[!0-9-]*) echo "alertmanager: ALERT_TELEGRAM_CHAT_ID deve ser numérico" >&2; exit 2 ;;
    esac
    printf '    telegram_configs:\n      - bot_token: %s\n        chat_id: %s\n        parse_mode: ""\n' \
      "$(q "$ALERT_TELEGRAM_BOT_TOKEN")" "$ALERT_TELEGRAM_CHAT_ID"
  fi
  [ -z "${ALERT_SLACK_WEBHOOK_URL:-}" ] || printf '    slack_configs:\n      - api_url: %s\n' "$(q "$ALERT_SLACK_WEBHOOK_URL")"
  [ -z "${ALERT_DISCORD_WEBHOOK_URL:-}" ] || printf '    discord_configs:\n      - webhook_url: %s\n' "$(q "$ALERT_DISCORD_WEBHOOK_URL")"
  [ -z "${ALERT_WEBHOOK_URL:-}" ] || printf '    webhook_configs:\n      - url: %s\n' "$(q "$ALERT_WEBHOOK_URL")"
} > "$config"

if ! grep -q '_configs:' "$config"; then
  echo "alertmanager: nenhum destino definido no .env (veja ALERT_* em .env.example)" >&2
  exit 2
fi

[ "${1:-}" = "--generate-only" ] && exit 0
exec /bin/alertmanager --config.file="$config" --storage.path=/alertmanager
