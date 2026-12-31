# Segurança do OrbNOC

Detalhes dos mecanismos de segurança. Para reportar vulnerabilidades, veja a [Política de Segurança](../SECURITY.md); para configuração, as variáveis do [README](../README.md#configuração).

## Visão geral

A aplicação incorpora mecanismos de segurança para proteger credenciais, sessões e operações de monitoramento.

- **Proteção de senhas:** armazenamento utilizando Argon2 e limitação de tentativas de login por IP e usuário.
- **Sessões seguras:** cookies `httpOnly`, `SameSite=Lax` e assinatura HS256.
- **Proteção CSRF:** validação de origem em requisições que alteram estado.
- **Validação de destinos:** bloqueio de loopback, link-local, endereços de metadados de nuvem, multicast e endereços reservados. O acesso a redes privadas pode ser desabilitado.
- **Execução segura de comandos:** `ping` e `traceroute` são executados sem shell, com argumentos separados e endereços previamente resolvidos e validados.
- **Cabeçalhos HTTP:** Content Security Policy (CSP), `X-Frame-Options`, `X-Content-Type-Options: nosniff` e HSTS em produção.

## Sessões, alvos e alertas

- **Sessões revogáveis**: o JWT leva `tv` (`users.token_version`) e `sid` (uma linha em `user_sessions` por login). Troca de senha, redefinição por admin, desativação incrementam a versão e derrubam todos os tokens antigos (inclusive o WebSocket); o logout remove só a sessão atual, sem deslogar os outros dispositivos. Tokens emitidos antes das sessões individuais (sem `sid`) valem até expirar e, nesse caso, o logout ainda derruba todas as sessões. Novo: `POST /api/auth/password` (`current_password`, `new_password`).
- **Autenticação**: usuário (ou e-mail) e senha, com verificação em duas etapas (TOTP) opcional por usuário. O segredo fica cifrado, cada código vale uma vez, as tentativas são limitadas por usuário e há 10 códigos de recuperação de uso único (guardados como hash). Ativar ou desativar encerra as outras sessões. Um admin pode redefinir a de outro usuário; para o próprio admin sem celular e sem códigos, `ADMIN_FORCE_RESET=true` também desliga o 2FA. Se a instalação for exposta à internet, restrinja o acesso (VPN, lista de IPs ou autenticação no proxy).
- **Alvos por papel**: `USER_ALLOWED_CIDRS` limita as redes privadas que usuários comuns monitoram (monitores, `/ports`, `/traceroute`, ping); admins não são limitados. `MAX_DEVICES_PER_USER` e `MIN_INTERVAL_SECONDS` limitam abuso. O `NetGuard` agora trata NAT64, 6to4, Teredo e `fec0::/10`.
- **Comunidade SNMP**: cifrada no banco com a mesma chave dos demais segredos, omitida das respostas da API e recifrada na inicialização após rotação. O SNMP v2c a envia em texto puro na rede: use uma comunidade somente leitura em rede de gerência.
- **Rotação de chaves**: defina a nova `JWT_SECRET`/`ENCRYPTION_KEY` e mova a antiga para `JWT_SECRET_PREVIOUS`/`ENCRYPTION_KEY_PREVIOUS`. Segredos cifrados passam a ter versão e `kid` (`v1.<kid>.…`) e são recifrados ao serem lidos.
- **Alertas**: recuperação só após 2 sucessos seguidos; alerta de latência após 2 amostras acima do limite e normalização abaixo de 90% dele (histerese); o envio ao Telegram tem novas tentativas, log e a métrica `orbnoc_notifications_total{outcome}`; as notificações saem de uma fila no banco gravada junto com o evento, então uma queda do processo não perde o alerta (entrega "pelo menos uma vez"; ver [Referência](REFERENCIA.md#entrega-das-notificações)). Silêncio de manutenção: `PATCH /api/devices/{id}` com `maintenance_until` (ISO-8601, até 30 dias). Supressão por dependência: `parent_id` (se o pai está offline, queda e latência dos filhos não notificam; o evento continua registrado).
- **Rate limit compartilhado**: as janelas (login por IP+usuário, por usuário e por IP; cadastro; diagnóstico; checagens manuais — ping e teste de porta, 120 por minuto por usuário; troca de senha) ficam na tabela `rate_limits` do PostgreSQL (`UNLOGGED`, relógio do banco), então valem para todas as réplicas e sobrevivem a restart do app. A retenção do monitor remove as janelas vencidas. Se o banco reiniciar após um crash, a tabela volta vazia (efeito: os contadores zeram).
- **Cache de sessão**: o usuário dono de uma sessão válida fica `AUTH_CACHE_SECONDS` (padrão 5; 0 desliga) em memória, o que tira as consultas a `users`/`user_sessions` de cada requisição e do handshake do WebSocket. Só resultados positivos são guardados. Troca de senha, mudança de perfil, desativação, remoção e logout esvaziam o cache **nesta réplica** na hora; com várias réplicas, a revogação feita em outra chega aqui em até `AUTH_CACHE_SECONDS`. Se esse atraso não for aceitável, use `AUTH_CACHE_SECONDS=0`.
- **Escala**: vencimento filtrado no SQL, histórico e gravações em lote, sondas fora do tick e gravadas em lotes à medida que terminam (ticks com a concorrência esgotada são contados), métrica `orbnoc_monitor_round_duration_seconds`, e `pg_try_advisory_lock` para só uma réplica monitorar. Teste de carga: `mvn verify -Dit.test=MonitorLoadIT -Dorbnoc.load=true -Dorbnoc.load.devices=5000`.
- **Auditoria**: `access_logs` registra também ações de admin (`admin.user_*`) e eventos de conta (senha), com `detail`.
