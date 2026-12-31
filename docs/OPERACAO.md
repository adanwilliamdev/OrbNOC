# Operação

Guia de implantação e manutenção do OrbNOC. Voltar ao [README](../README.md).

## Produção com Docker Compose

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml --profile https up -d
```

O arquivo `docker-compose.prod.yml` recusa subir sem `ENCRYPTION_KEY` e `PUBLIC_URL`, força cookie `Secure` e mantém demo, cadastro aberto e reset de senha desligados.

## Provedores PostgreSQL

A aplicação aceita tanto URLs JDBC convencionais quanto URLs no formato `postgresql://`, utilizado por provedores como Neon, Supabase e Render.

**Formato JDBC:**

```text
jdbc:postgresql://localhost:5432/orbnoc
```

Utilize `DATABASE_USER` e `DATABASE_PASSWORD` para informar as credenciais.

**Formato PostgreSQL:**

```text
postgresql://usuario:senha@host:5432/banco?sslmode=require
```

## Permissões para ICMP no Linux

Para permitir sockets de datagrama ICMP sem executar a aplicação como root:

```bash
sudo sysctl -w net.ipv4.ping_group_range="0 2147483647"
```

Se o ICMP não estiver disponível, o monitor utiliza conexões TCP como alternativa. O endpoint `/health` informa o modo ativo.

## Recuperação de acesso administrativo

1. Defina `ADMIN_PASSWORD` com a nova senha.
2. Configure `ADMIN_FORCE_RESET=true`.
3. Reinicie o serviço.
4. Após recuperar o acesso, remova `ADMIN_FORCE_RESET` ou redefina-o para `false` e reinicie novamente.

## Backup e restauração

O serviço `backup` do `docker-compose.yml` gera um dump do PostgreSQL (`pg_dump -Fc`) a cada `BACKUP_INTERVAL_HOURS` (padrão 24) no volume `backups`, com escrita atômica e rotação de `BACKUP_KEEP_DAYS` dias (padrão 14). Scripts em `ops/backup.sh` e `ops/restore-test.sh`.

```bash
# dumps existentes
docker compose exec backup ls -lh /backups
# restaura o dump mais recente num banco temporário e confere as tabelas e a contagem de usuários
docker compose exec backup sh /ops/restore-test.sh
```

O CI executa esse mesmo fluxo (job `backup-restore`).

### Cópia fora do servidor

Com `BACKUP_REMOTE`, `BACKUP_ENCRYPTION_PASSWORD` e as variáveis `BACKUP_S3_*` no `.env` (ver `.env.example`):

```bash
docker compose --profile offsite up -d
docker compose logs backup-offsite
```

Os dumps são cifrados antes de sair do servidor e mantidos por `BACKUP_OFFSITE_KEEP_DAYS` dias (padrão 30). **Guarde a senha da cifra, o `.env` e a `ENCRYPTION_KEY` fora do servidor.** Falhas aparecem só no log deste serviço. Para recuperar os arquivos:

```bash
mkdir -p restore
docker compose --profile offsite run --rm -v "$PWD/restore:/restore" backup-offsite 'sh /ops/offsite.sh restore'
```

## Métricas (Prometheus)

O Actuator roda numa porta de gestão separada (`MANAGEMENT_PORT`, padrão `9091`), que o compose **não publica**. Endpoints: `/actuator/health` (com probes), `/actuator/info` e `/actuator/prometheus`. Métricas próprias:

| Métrica | Descrição |
|---|---|
| `orbnoc_devices{status}` | dispositivos por status (online, offline, unknown) |
| `orbnoc_monitor_heartbeat_age_seconds` | idade do último ciclo do monitor |
| `orbnoc_monitor_last_round_devices` | dispositivos checados na última rodada |
| `orbnoc_probe_results_total{method,outcome}` | sondas por método e resultado (ok/fail) |
| `orbnoc_events_total{kind,severity}` | eventos gerados (quedas, recuperações, SLA...) |

Para subir o Prometheus e o Alertmanager: `docker compose --profile monitoring up -d` (UI em `http://127.0.0.1:9090`; arquivos em `ops/`). Antes, defina no `.env` ao menos um destino: `ALERT_TELEGRAM_BOT_TOKEN` e `ALERT_TELEGRAM_CHAT_ID`, `ALERT_SLACK_WEBHOOK_URL`, `ALERT_DISCORD_WEBHOOK_URL` ou `ALERT_WEBHOOK_URL`; sem isso o Alertmanager não sobe. Como ele roda no mesmo servidor, a queda da máquina inteira só é percebida por um verificador externo apontado para `/health`.

## Atualizações

Faça backup do banco antes de atualizar e não mantenha réplicas da versão antiga rodando durante o processo. As migrações rodam na inicialização.

### Versões com 2FA (V7 e V13)

A migração `V7` roda automaticamente na inicialização e **apaga** os segredos TOTP e os códigos de recuperação. Faça um backup do banco antes e não mantenha réplicas da versão antiga rodando durante a atualização. A `V13` traz o recurso de volta, desativado: quem usava precisa cadastrar de novo.

### Comunidades SNMP cifradas (V10)

A migração `V10` e a primeira inicialização cifram as comunidades SNMP já gravadas (com `ENCRYPTION_KEY`). Faça backup antes e não mantenha réplicas da versão antiga rodando durante a atualização: elas enviariam o texto cifrado como comunidade. Voltar à versão anterior exige restaurar o backup ou regravar as comunidades.

### Silenciamento, SLA e novas funções (V14 e V15)

A V14 passa a excluir do SLA as amostras colhidas em manutenção (apenas dados novos). A V15 adiciona pausa de monitores, lembrete de queda e páginas de status.
