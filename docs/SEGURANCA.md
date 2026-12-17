# Segurança do OrbNOC

Detalhes dos mecanismos de segurança. Para reportar vulnerabilidades, veja a [Política de Segurança](../SECURITY.md); para configuração, as variáveis do [README](../README.md#-configuração).

## Visão geral

A aplicação incorpora mecanismos de segurança para proteger credenciais, sessões e operações de monitoramento.

- **Proteção de senhas:** armazenamento utilizando Argon2 e limitação de tentativas de login por IP e usuário.
- **Sessões seguras:** cookies `httpOnly`, `SameSite=Lax` e assinatura HS256.
- **Proteção CSRF:** validação de origem em requisições que alteram estado.
- **Validação de destinos:** bloqueio de loopback, link-local, endereços de metadados de nuvem, multicast e endereços reservados. O acesso a redes privadas pode ser desabilitado.
- **Execução segura de comandos:** `ping` e `traceroute` são executados sem shell, com argumentos separados e endereços previamente resolvidos e validados.
- **Cabeçalhos HTTP:** Content Security Policy (CSP), `X-Frame-Options`, `X-Content-Type-Options: nosniff` e HSTS em produção.

## Sessões, 2FA, alvos e alertas

- **Sessões revogáveis**: o JWT leva `tv` (`users.token_version`) e `sid` (uma linha em `user_sessions` por login). Troca de senha, redefinição por admin, desativação e ativação/remoção do 2FA incrementam a versão e derrubam todos os tokens antigos (inclusive o WebSocket); o logout remove só a sessão atual, sem deslogar os outros dispositivos. Tokens emitidos antes das sessões individuais (sem `sid`) valem até expirar e, nesse caso, o logout ainda derruba todas as sessões. Novo: `POST /api/auth/password` (`current_password`, `new_password`).
- **2FA (TOTP)**: `POST /api/auth/2fa/setup` → `enable` (`code`) → `disable` (`password`, `code`). Com 2FA ativo, o login exige `totp_code`.
  - **Anti-replay**: o passo de 30 s do último código aceito fica em `users.totp_last_step` (gravação atômica); o mesmo código, ou um de passo anterior, é recusado mesmo dentro da janela de ±30 s. Vale no login, no `enable`, no `disable` e na regeneração de códigos. Consequência: dois logins seguidos exigem códigos de passos diferentes (espere o app trocar o código).
  - **Códigos de recuperação**: o `enable` devolve 10 códigos (`recovery_codes`, formato `XXXX-XXXX-XXXX-XXXX`, 80 bits) que só aparecem naquela resposta; no banco fica o SHA-256 (`user_recovery_codes`). Cada um vale uma vez e pode ser enviado no lugar de `totp_code` no login e no `disable`. `POST /api/auth/2fa/recovery-codes` (`password`, `code`) gera um conjunto novo e invalida o anterior. Cada uso fica na auditoria (`totp_recovery_used`, com quantos restam).
  - **Reset pelo admin**: `DELETE /api/users/{id}/2fa` (botão "Resetar 2FA" em /users) remove segredo, passo e códigos do usuário e derruba as sessões dele; no próximo login ele entra só com a senha. Não vale para a própria conta (use o `disable`). Auditado como `admin.user_2fa_reset`. Último recurso, sem nenhum admin acessível: `ADMIN_FORCE_RESET=true` agora também remove o 2FA do admin.
  - **Rate limit**: `enable`, `disable` e a regeneração de códigos dividem um orçamento de `LOGIN_MAX_ATTEMPTS` falhas por usuário a cada `LOGIN_WINDOW_SECONDS` (429 ao estourar).
- **Alvos por papel**: `USER_ALLOWED_CIDRS` limita as redes privadas que usuários comuns monitoram (monitores, `/ports`, `/traceroute`, ping); admins não são limitados. `MAX_DEVICES_PER_USER` e `MIN_INTERVAL_SECONDS` limitam abuso. O `NetGuard` agora trata NAT64, 6to4, Teredo e `fec0::/10`.
- **Rotação de chaves**: defina a nova `JWT_SECRET`/`ENCRYPTION_KEY` e mova a antiga para `JWT_SECRET_PREVIOUS`/`ENCRYPTION_KEY_PREVIOUS`. Segredos cifrados passam a ter versão e `kid` (`v1.<kid>.…`) e são recifrados ao serem lidos.
- **Alertas**: recuperação só após 2 sucessos seguidos; alerta de latência após 2 amostras acima do limite e normalização abaixo de 90% dele (histerese); o envio ao Telegram tem novas tentativas, log e a métrica `orbnoc_notifications_total{outcome}`; as notificações saem de uma fila no banco gravada junto com o evento, então uma queda do processo não perde o alerta (entrega "pelo menos uma vez"; ver README). Silêncio de manutenção: `PATCH /api/devices/{id}` com `maintenance_until` (ISO-8601, até 30 dias). Supressão por dependência: `parent_id` (se o pai está offline, queda e latência dos filhos não notificam; o evento continua registrado).
- **Rate limit compartilhado**: as janelas (login por IP+usuário, por usuário e por IP; cadastro; diagnóstico; troca de senha; gestão do 2FA) ficam na tabela `rate_limits` do PostgreSQL (`UNLOGGED`, relógio do banco), então valem para todas as réplicas e sobrevivem a restart do app. A retenção do monitor remove as janelas vencidas. Se o banco reiniciar após um crash, a tabela volta vazia (efeito: os contadores zeram).
- **Cache de sessão**: o usuário dono de uma sessão válida fica `AUTH_CACHE_SECONDS` (padrão 5; 0 desliga) em memória, o que tira as consultas a `users`/`user_sessions` de cada requisição e do handshake do WebSocket. Só resultados positivos são guardados. Troca de senha, 2FA, mudança de perfil, desativação, remoção e logout esvaziam o cache **nesta réplica** na hora; com várias réplicas, a revogação feita em outra chega aqui em até `AUTH_CACHE_SECONDS`. Se esse atraso não for aceitável, use `AUTH_CACHE_SECONDS=0`.
- **Escala**: vencimento filtrado no SQL, histórico e gravações em lote, rodada fora do tick (ticks pulados contados), métrica `orbnoc_monitor_round_duration_seconds`, e `pg_try_advisory_lock` para só uma réplica monitorar. Teste de carga: `mvn verify -Dit.test=MonitorLoadIT -Dorbnoc.load=true -Dorbnoc.load.devices=5000`.
- **Auditoria**: `access_logs` registra também ações de admin (`admin.user_*`) e eventos de conta (senha, 2FA), com `detail`.
