# Roadmap

Áreas que ainda limitam o OrbNOC, em ordem sugerida. Cada item cabe em uma migração e um PR próprios.

## Feito
- Tipos de checagem HTTP, HTTPS (status e palavra-chave), certificado SSL e DNS.
- Grupos de monitores.
- Webhook de alertas (Slack, Discord, JSON genérico).
- Incidentes: início, fim e duração de cada queda (`/incidents`).
- Checagem SNMP v2c (só `sysUpTime`).

## Próximos passos

1. **Painel por grupo.** Filtro e totais por grupo no painel, no mapa e no wallboard; o campo `group_name` já existe.
2. **Janelas de manutenção recorrentes.** Hoje há só um silêncio único (`maintenance_until`, até 30 dias). Agenda semanal/mensal por monitor ou grupo.
3. **Mais canais.** E-mail (SMTP), Microsoft Teams, Pushover. O `WebhookService` é o modelo: segredo cifrado em `notification_channels`.
4. **Escolha de canal por monitor/gravidade.** Hoje todo alerta vai para todos os canais ativos do usuário.
5. **Página de status pública** (somente leitura, por grupo), com histórico de incidentes.
6. **Notas em incidentes.** Registrar causa e ações tomadas.
7. **Tokens de API.** Chaves de uso pessoal com escopo, para automação sem cookie de sessão.
8. **Checagens adicionais.** SNMP com interfaces, CPU e memória (e SNMPv3), TCP com envio/espera de texto (banner), UDP, consulta a banco, heartbeat passivo ("push" de cron jobs).
9. **Verificação a partir de vários locais.** Agentes remotos para distinguir "o site caiu" de "a minha rede caiu".
10. **Relatórios.** SLA por grupo, relatório mensal agendado por e-mail.

## Limitações conhecidas

- A checagem DNS usa o resolvedor do servidor onde o OrbNOC roda; não há como escolher outro servidor de nomes.
- O envio de webhook valida o destino e depois deixa o cliente HTTP do JDK resolver o nome de novo; uma janela curta de DNS rebinding continua possível. Em ambientes sensíveis, use `ALLOW_PRIVATE_NETWORKS=false` e `USER_ALLOWED_CIDRS`.
- HTTP/HTTPS é HTTP/1.1 sem compressão, redirecionamentos, autenticação ou corpo de requisição (somente `GET`).
- Não há verificação em duas etapas: o acesso depende só de usuário e senha.
