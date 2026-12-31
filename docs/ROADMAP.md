# Roadmap

Áreas que ainda limitam o OrbNOC, em ordem sugerida. Cada item cabe em uma migração e um PR próprios.

## Feito
- Tipos de checagem HTTP, HTTPS (status e palavra-chave), certificado SSL e DNS.
- Grupos de monitores.
- Webhook de alertas (Slack, Discord, JSON genérico).
- Incidentes: início, fim e duração de cada queda (`/incidents`).
- Checagem SNMP v2c (só `sysUpTime`).
- Filtro e totais por grupo (painel e wallboard).
- Alertas por e-mail agrupados.
- Janelas de manutenção semanais.
- Verificação em duas etapas opcional.

- Pausa de monitores, importação e exportação em CSV, lembrete de queda e página de status por grupo.

## Próximos passos

1. **Grupo no mapa de rede.** Painel e wallboard já filtram por grupo; o mapa ainda não.
2. **Manutenção mensal.** Hoje a recorrência é semanal.
3. **Mais canais.** Microsoft Teams, Pushover.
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
- O SLA só exclui manutenções a partir da atualização para a V14; amostras antigas continuam contando.
