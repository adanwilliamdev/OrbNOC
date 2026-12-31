# Referência

Comportamento das checagens e das notificações. Voltar ao [README](../README.md).

## Tipos de checagem

| Tipo | O que verifica | Campos específicos (API) |
|---|---|---|
| `icmp` | Ping (com fallback TCP se o ambiente bloquear ICMP) | — |
| `tcp` | Conexão a uma porta | `port` (obrigatório) |
| `http` / `https` | Resposta HTTP: status e, opcionalmente, texto no corpo | `port`, `http_path` (padrão `/`), `expected_status` (padrão `200-399`; aceita `200`, `200-299`, `200-299,301`), `keyword` |
| `ssl` | Handshake TLS e validade do certificado | `port` (padrão 443), `cert_warn_days` (padrão 14) |
| `dns` | Resolução de um nome | `dns_record_type` (A, AAAA, CNAME, MX, TXT, NS), `dns_expected` |
| `snmp` | Resposta SNMP v2c a um GET de `sysUpTime` (não coleta interfaces, CPU ou memória) | `port` (padrão 161), `keyword` = comunidade (padrão `public`; cifrada no banco e nunca devolvida pela API) |

Todos aceitam também `group_name`. O campo `ip` guarda o host (ou o domínio, no tipo `dns`).

```bash
# monitor HTTPS com palavra-chave e aviso de certificado 21 dias antes do vencimento
curl -X POST http://localhost:8080/api/devices -b cookies.txt -H 'Content-Type: application/json' -d '{
  "name": "Site", "ip": "www.exemplo.com", "check_type": "https",
  "http_path": "/saude", "expected_status": "200", "keyword": "ok",
  "cert_warn_days": 21, "group_name": "Produção"
}'
```

Como funciona:

- **Latência** é o tempo total da checagem (conexão, TLS e resposta), então limite de latência (SLA), jitter e relatórios valem para todos os tipos.
- **Certificado:** quando faltam `cert_warn_days` dias (ou menos), nasce um alerta `cert_expiring` (aviso; crítico com 7 dias ou menos), uma única vez. Ao renovar, `cert_renewed` fecha o alerta. Certificado expirado, inválido ou emitido para outro nome faz a checagem falhar, com o motivo em `last_error`.
- **Segurança:** a conexão vai sempre para o IP já validado pela política de alvos (evita DNS rebinding), com SNI e verificação do nome do host. **Redirecionamentos não são seguidos** (um 3xx é só um status), então um alvo público não leva o servidor para dentro da rede. O corpo lido para a palavra-chave é limitado a 256 KB. A checagem `dns` vigia um nome, não um endereço alcançável, e por isso só tem a sintaxe validada.
- **Unicidade:** o que identifica um monitor é host + tipo + porta + caminho + registro. Dá para vigiar ping, HTTPS e certificado do mesmo host; repetir exatamente a mesma combinação continua sendo conflito (409).
- Os campos de outro tipo são descartados ao salvar (um monitor ICMP não guarda `keyword`). Trocar `check_type` por `PATCH` revalida tudo.

## Webhook de alertas

`GET | PUT | DELETE /api/alerts/webhook` (botão "Webhook" no painel). O `PUT` recebe `enabled`, `url` e `flavor` (`slack`, `discord` ou `generic`) e envia uma mensagem de teste ao ativar. A URL passa pela mesma política de alvos dos monitores, é guardada cifrada e nunca é devolvida pela API. O formato `generic` envia JSON estruturado:

```json
{"source": "orbnoc", "kind": "offline", "severity": "error", "message": "...", "text": "...",
 "device": {"id": 1, "name": "Roteador", "host": "10.0.0.1", "check_type": "icmp", "status": "offline", "group": null},
 "timestamp": "2026-12-13T12:00:00Z"}
```

Métrica: `orbnoc_webhook_notifications_total{outcome}` (ok, failed, undecryptable).

## Entrega das notificações

O evento e a intenção de notificar são gravados **na mesma transação** (`events.notify_pending`, migração V6). Quem entrega é o `NotificationDispatcher`: reserva lotes da fila com `FOR UPDATE SKIP LOCKED`, envia ao Telegram e ao webhook e só então marca o evento como concluído (`notified_at`). Consequências:

- Se o processo cair entre gravar o evento e enviar o alerta, nada se perde: a reserva expira (5 min) e o evento é entregue na próxima subida. A garantia é *pelo menos uma vez*; nesse caso raro o mesmo alerta pode chegar duplicado.
- O destino do Telegram e o webhook de cada usuário são carregados uma vez por lote, não uma vez por evento (importante numa queda em massa).
- Uma falha definitiva (após `NOTIFICATION_ATTEMPTS` tentativas) encerra o evento e fica no log e na métrica; um destino quebrado não trava os demais alertas.
- Eventos de dispositivos em manutenção, ou cujo pai na topologia já está offline, continuam registrados mas não notificam (`orbnoc_notifications_total{outcome="suppressed"}`). Eventos pendentes há mais de 24 h são descartados sem envio (`outcome="expired"`).
- A checagem manual (`POST /api/devices/{id}/ping`) usa o mesmo caminho, então também respeita manutenção e supressão por dependência.
