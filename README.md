# OrbNOC — Monitoramento de Redes em Tempo Real

<p align="center">
  <img src="docs/img/OrbNOC_capa.png" alt="OrbNOC" width="720">
</p>

<h1 align="center">OrbNOC</h1>

<p align="center">
  Plataforma de monitoramento de redes em tempo real, desenvolvida 100% em Java.
</p>

<p align="center">
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-orange">
  <img alt="Spring Boot 3.5" src="https://img.shields.io/badge/Spring%20Boot-3.5-6db33f">
  <img alt="PostgreSQL 16" src="https://img.shields.io/badge/PostgreSQL-16-336791">
  <img alt="Licença MIT" src="https://img.shields.io/badge/Licen%C3%A7a-MIT-blue">
</p>

---

## 📡 Sobre o Projeto

O OrbNOC é uma plataforma de monitoramento de infraestrutura de rede que acompanha a disponibilidade e a latência de roteadores, switches, servidores e serviços.

Com atualização em tempo real, alertas automatizados e relatórios de SLA, a aplicação permite identificar indisponibilidades, acompanhar métricas e centralizar a visibilidade operacional em um único painel.

## ✨ Recursos

- **Monitoramento contínuo:** seis tipos de checagem (ICMP, TCP, HTTP, HTTPS, certificado SSL e DNS), com intervalos configuráveis e limite de falhas por monitor. Um alvo só é marcado como offline após um número configurado de falhas consecutivas, reduzindo falsos alarmes. Veja [Tipos de checagem](#-tipos-de-checagem).
- **Atualização em tempo real:** painel, mapa e wallboard atualizados via WebSocket, sem recarregar a página.
- **Alertas inteligentes:** notificações de queda, recuperação, latência acima do limite de SLA e certificado perto de vencer, com confirmação de leitura e envio opcional por Telegram e por webhook (Slack, Discord ou JSON genérico). Tokens e URLs de webhook são armazenados de forma criptografada.
- **Grupos:** cada monitor pode pertencer a um grupo (ex.: "Produção", "Filial SP"), exibido no painel e incluído na busca.
- **Mapa de rede:** visualizações hierárquica, radial e em grade, com zoom e movimentação.
- **Relatórios de SLA:** análises de 24 horas, 7 dias e 30 dias, com exportação para CSV e Excel e versão para impressão.
- **Diagnóstico de rede:** ferramentas de ping, traceroute, consulta DNS e teste de portas executadas pelo servidor.
- **Wallboard para NOC:** painel em tela cheia, ideal para monitores e TVs de centros de operações.
- **Controle de acesso:** perfis de administrador e usuário, com isolamento dos dispositivos de cada usuário.

## 🏗️ Arquitetura

A aplicação utiliza uma arquitetura monolítica modular, com um único serviço Spring Boot responsável pela API REST, renderização das páginas, comunicação em tempo real e monitoramento em segundo plano.

O PostgreSQL armazena os dados, enquanto threads virtuais do Java permitem executar verificações de rede concorrentes.

```text
Navegador ── HTTP/WebSocket ──► OrbNOC (Spring Boot) ── JDBC ──► PostgreSQL
                                      │
                                      ├── API REST (/api/...)
                                      ├── Interface web (Thymeleaf)
                                      ├── WebSocket (/ws)
                                      └── Monitor em segundo plano
                                           ├── Verificações ICMP/TCP
                                           ├── Coleta de métricas
                                           └── Geração de alertas
```

### 🧰 Tecnologias

| Camada | Tecnologia |
|---|---|
| Linguagem e runtime | Java 21, threads virtuais |
| Backend | Spring Boot 3.5, Spring Web, Spring JDBC (`JdbcTemplate`) |
| Interface | Thymeleaf, CSS próprio e JavaScript sem dependências |
| Banco de dados | PostgreSQL 16 |
| Migrações | Flyway |
| Comunicação em tempo real | WebSocket |
| Segurança | Argon2, cookies de sessão assinados com HS256 e AES-256-GCM |
| Exportação | Apache POI (XLSX) |
| Testes | Testcontainers e testes unitários e de integração |
| Observabilidade | Actuator, Micrometer e Prometheus |
| Qualidade | JaCoCo (gate de cobertura), Spotless, OWASP Dependency-Check e Dependabot |
| Infraestrutura | Docker (jar em camadas), Docker Compose e Caddy |

---

## ⚙️ Como Executar

### 🐳 Com Docker (recomendado)

**1.** Clone o repositório e acesse a pasta do projeto.

```bash
git clone https://github.com/adanwilliamdev/OrbNOC.git
cd OrbNOC
```

**2.** Crie o arquivo de configuração:

```bash
cp .env.example .env
```

**3.** Edite o arquivo `.env` e configure as variáveis necessárias, incluindo `POSTGRES_PASSWORD`, `JWT_SECRET` e `ADMIN_PASSWORD`.

Para gerar um segredo seguro, utilize:

```bash
openssl rand -base64 48
```

**4.** Inicie a aplicação:

```bash
docker compose up -d --build
```

**5.** Acesse:

http://localhost:8080

Entre com as credenciais de administrador definidas no arquivo `.env`.

### 🔒 HTTPS automático com Caddy

Se você possui um domínio apontado para o servidor, configure as variáveis no `.env`:

```dotenv
SITE_ADDRESS=noc.exemplo.com
PUBLIC_URL=https://noc.exemplo.com
COOKIE_SECURE=true
```

Inicie os serviços com o perfil HTTPS:

```bash
docker compose --profile https up -d
```

### 💻 Sem Docker (desenvolvimento)

**Requisitos:**

- JDK 21
- Maven 3.9 ou superior
- PostgreSQL acessível

Configure as variáveis de ambiente:

```bash
export DATABASE_URL=jdbc:postgresql://localhost:5432/orbnoc
export DATABASE_USER=orbnoc
export DATABASE_PASSWORD=orbnoc
export ADMIN_PASSWORD='Troque123'
```

Execute a aplicação:

```bash
mvn spring-boot:run
```

#### Permissões para ICMP no Linux

Para permitir sockets de datagrama ICMP sem executar a aplicação como root:

```bash
sudo sysctl -w net.ipv4.ping_group_range="0 2147483647"
```

Se o ICMP não estiver disponível, o monitor utiliza conexões TCP como alternativa. O endpoint `/health` informa o modo ativo.

### 🌐 Compatibilidade com provedores PostgreSQL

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

---

## 🔧 Configuração

A configuração é realizada por variáveis de ambiente. Consulte o arquivo [`.env.example`](.env.example).

| Variável | Padrão | Descrição |
|---|---|---|
| `JWT_SECRET` | — | Segredo para assinatura da sessão. Obrigatório em produção, com pelo menos 32 caracteres. |
| `ENCRYPTION_KEY` | Derivada de `JWT_SECRET` | Chave utilizada para proteger segredos armazenados no banco. |
| `ADMIN_USERNAME` | `admin` | Nome do administrador inicial. |
| `ADMIN_EMAIL` | — | E-mail do administrador inicial. |
| `ADMIN_PASSWORD` | Vazio | Senha do administrador inicial. |
| `ADMIN_FORCE_RESET` | `false` | Redefine a senha de um administrador existente e remove o 2FA dele. |
| `AUTH_CACHE_SECONDS` | `5` | Cache do usuário/sessão por requisição (0 = desligado). Revogações de outra réplica levam até este tempo para valer. |
| `REGISTRATION_ENABLED` | `false` | Habilita o cadastro de usuários pela tela de login. |
| `PUBLIC_URL` | `http://localhost:8080` | URL pública da aplicação. |
| `EXTRA_ORIGINS` | — | Origens adicionais permitidas nas requisições que alteram estado. |
| `COOKIE_SECURE` | `true` em produção | Restringe o envio do cookie a conexões HTTPS. |
| `ALLOW_PRIVATE_NETWORKS` | `true` | Quando `false`, bloqueia alvos em redes privadas. |
| `ORBNOC_DEMO_SEED` | `false` | Semeia hosts de demonstração na inicialização (`SEED_DEMO_HOSTS` continua aceito). |
| `MONITOR_CONCURRENCY` | `20` | Número de verificações simultâneas. |
| `PROBE_TIMEOUT_SECONDS` | `2` | Tempo limite de cada verificação. |
| `METRICS_RETENTION_DAYS` | `14` | Retenção de amostras brutas. Agregados horários são mantidos por 400 dias. |

### ⚡ Otimizações de Performance

- **JPA/Hibernate removido.** A persistência usa `spring-boot-starter-jdbc` e `JdbcTemplate` com SQL explícito
  (`INSERT ... RETURNING id`, `JOIN`s no lugar de lazy loading). Menos classes carregadas, sem *bootstrap* do
  Hibernate e sem proxies/dirty checking: o início fica mais rápido e o consumo de memória menor.
- **`spring.main.lazy-initialization=true`.** Os beans são criados sob demanda. Flyway, os *runners*
  (`AdminBootstrap`, `DemoSeed`) e o monitor (`ApplicationReadyEvent`) continuam sendo executados na inicialização.
- **Seed controlado por propriedade.** `DemoSeed` só existe com `orbnoc.demo.seed=true` (`ORBNOC_DEMO_SEED`) e checa
  `existsByUserIdAndIp` antes de inserir.
- **Health sem banco.** `GET /health/live` responde `200` sem tocar no banco (usado pelo `HEALTHCHECK` do Docker);
  `GET /health` continua verificando banco e monitor.

| Métrica | Antes (JPA) | Depois (JDBC) |
|---|---|---|
| Tempo de boot | _medir_ | _medir_ |
| Memória (RSS após o boot) | _medir_ | _medir_ |

> Meça com o mesmo hardware e `JAVA_OPTS`: o tempo de boot aparece no log (`Started OrbNocApplication in X s`) e a
> memória com `docker stats`. Preencha a tabela com os seus números.

### Recuperação de acesso administrativo

1. Defina `ADMIN_PASSWORD` com a nova senha.
2. Configure `ADMIN_FORCE_RESET=true`.
3. Reinicie o serviço.
4. Após recuperar o acesso, remova `ADMIN_FORCE_RESET` ou redefina-o para `false` e reinicie novamente.

---

## 🛡️ Segurança

A aplicação incorpora mecanismos de segurança para proteger credenciais, sessões e operações de monitoramento.

- **Proteção de senhas:** armazenamento utilizando Argon2 e limitação de tentativas de login por IP e usuário.
- **Sessões seguras:** cookies `httpOnly`, `SameSite=Lax` e assinatura HS256.
- **Proteção CSRF:** validação de origem em requisições que alteram estado.
- **Validação de destinos:** bloqueio de loopback, link-local, endereços de metadados de nuvem, multicast e endereços reservados. O acesso a redes privadas pode ser desabilitado.
- **Execução segura de comandos:** `ping` e `traceroute` são executados sem shell, com argumentos separados e endereços previamente resolvidos e validados.
- **Cabeçalhos HTTP:** Content Security Policy (CSP), `X-Frame-Options`, `X-Content-Type-Options: nosniff` e HSTS em produção.

Consulte também a [Política de Segurança](SECURITY.md).

---

### 🔎 Tipos de checagem

| Tipo | O que verifica | Campos específicos (API) |
|---|---|---|
| `icmp` | Ping (com fallback TCP se o ambiente bloquear ICMP) | — |
| `tcp` | Conexão a uma porta | `port` (obrigatório) |
| `http` / `https` | Resposta HTTP: status e, opcionalmente, texto no corpo | `port`, `http_path` (padrão `/`), `expected_status` (padrão `200-399`; aceita `200`, `200-299`, `200-299,301`), `keyword` |
| `ssl` | Handshake TLS e validade do certificado | `port` (padrão 443), `cert_warn_days` (padrão 14) |
| `dns` | Resolução de um nome | `dns_record_type` (A, AAAA, CNAME, MX, TXT, NS), `dns_expected` |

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

### 🔔 Webhook de alertas

`GET | PUT | DELETE /api/alerts/webhook` (botão "Webhook" no painel). O `PUT` recebe `enabled`, `url` e `flavor` (`slack`, `discord` ou `generic`) e envia uma mensagem de teste ao ativar. A URL passa pela mesma política de alvos dos monitores, é guardada cifrada e nunca é devolvida pela API. O formato `generic` envia JSON estruturado:

```json
{"source": "orbnoc", "kind": "offline", "severity": "error", "message": "...", "text": "...",
 "device": {"id": 1, "name": "Roteador", "host": "10.0.0.1", "check_type": "icmp", "status": "offline", "group": null},
 "timestamp": "2026-12-13T12:00:00Z"}
```

Métrica: `orbnoc_webhook_notifications_total{outcome}` (ok, failed, undecryptable).

### 🔐 Sessões, 2FA, alvos e alertas

- **Sessões revogáveis**: o JWT leva `tv` (`users.token_version`) e `sid` (uma linha em `user_sessions` por login). Troca de senha, redefinição por admin, desativação e ativação/remoção do 2FA incrementam a versão e derrubam todos os tokens antigos (inclusive o WebSocket); o logout remove só a sessão atual, sem deslogar os outros dispositivos. Tokens emitidos antes das sessões individuais (sem `sid`) valem até expirar e, nesse caso, o logout ainda derruba todas as sessões. Novo: `POST /api/auth/password` (`current_password`, `new_password`).
- **2FA (TOTP)**: `POST /api/auth/2fa/setup` → `enable` (`code`) → `disable` (`password`, `code`). Com 2FA ativo, o login exige `totp_code`.
  - **Anti-replay**: o passo de 30 s do último código aceito fica em `users.totp_last_step` (gravação atômica); o mesmo código, ou um de passo anterior, é recusado mesmo dentro da janela de ±30 s. Vale no login, no `enable`, no `disable` e na regeneração de códigos. Consequência: dois logins seguidos exigem códigos de passos diferentes (espere o app trocar o código).
  - **Códigos de recuperação**: o `enable` devolve 10 códigos (`recovery_codes`, formato `XXXX-XXXX-XXXX-XXXX`, 80 bits) que só aparecem naquela resposta; no banco fica o SHA-256 (`user_recovery_codes`). Cada um vale uma vez e pode ser enviado no lugar de `totp_code` no login e no `disable`. `POST /api/auth/2fa/recovery-codes` (`password`, `code`) gera um conjunto novo e invalida o anterior. Cada uso fica na auditoria (`totp_recovery_used`, com quantos restam).
  - **Reset pelo admin**: `DELETE /api/users/{id}/2fa` (botão "Resetar 2FA" em /users) remove segredo, passo e códigos do usuário e derruba as sessões dele; no próximo login ele entra só com a senha. Não vale para a própria conta (use o `disable`). Auditado como `admin.user_2fa_reset`. Último recurso, sem nenhum admin acessível: `ADMIN_FORCE_RESET=true` agora também remove o 2FA do admin.
  - **Rate limit**: `enable`, `disable` e a regeneração de códigos dividem um orçamento de `LOGIN_MAX_ATTEMPTS` falhas por usuário a cada `LOGIN_WINDOW_SECONDS` (429 ao estourar).
- **Alvos por papel**: `USER_ALLOWED_CIDRS` limita as redes privadas que usuários comuns monitoram (monitores, `/ports`, `/traceroute`, ping); admins não são limitados. `MAX_DEVICES_PER_USER` e `MIN_INTERVAL_SECONDS` limitam abuso. O `NetGuard` agora trata NAT64, 6to4, Teredo e `fec0::/10`.
- **Rotação de chaves**: defina a nova `JWT_SECRET`/`ENCRYPTION_KEY` e mova a antiga para `JWT_SECRET_PREVIOUS`/`ENCRYPTION_KEY_PREVIOUS`. Segredos cifrados passam a ter versão e `kid` (`v1.<kid>.…`) e são recifrados ao serem lidos.
- **Alertas**: recuperação só após 2 sucessos seguidos; alerta de latência após 2 amostras acima do limite e normalização abaixo de 90% dele (histerese); o envio ao Telegram tem novas tentativas, log e a métrica `orbnoc_notifications_total{outcome}`. Silêncio de manutenção: `PATCH /api/devices/{id}` com `maintenance_until` (ISO-8601, até 30 dias). Supressão por dependência: `parent_id` (se o pai está offline, queda e latência dos filhos não notificam; o evento continua registrado).
- **Rate limit compartilhado**: as janelas (login por IP+usuário, por usuário e por IP; cadastro; diagnóstico; troca de senha; gestão do 2FA) ficam na tabela `rate_limits` do PostgreSQL (`UNLOGGED`, relógio do banco), então valem para todas as réplicas e sobrevivem a restart do app. A retenção do monitor remove as janelas vencidas. Se o banco reiniciar após um crash, a tabela volta vazia (efeito: os contadores zeram).
- **Cache de sessão**: o usuário dono de uma sessão válida fica `AUTH_CACHE_SECONDS` (padrão 5; 0 desliga) em memória, o que tira as consultas a `users`/`user_sessions` de cada requisição e do handshake do WebSocket. Só resultados positivos são guardados. Troca de senha, 2FA, mudança de perfil, desativação, remoção e logout esvaziam o cache **nesta réplica** na hora; com várias réplicas, a revogação feita em outra chega aqui em até `AUTH_CACHE_SECONDS`. Se esse atraso não for aceitável, use `AUTH_CACHE_SECONDS=0`.
- **Escala**: vencimento filtrado no SQL, histórico e gravações em lote, rodada fora do tick (ticks pulados contados), métrica `orbnoc_monitor_round_duration_seconds`, e `pg_try_advisory_lock` para só uma réplica monitorar. Teste de carga: `mvn verify -Dit.test=MonitorLoadIT -Dorbnoc.load=true -Dorbnoc.load.devices=5000`.
- **Auditoria**: `access_logs` registra também ações de admin (`admin.user_*`) e eventos de conta (senha, 2FA), com `detail`.

## 🧪 Desenvolvimento e Testes

Execute os testes e as verificações de compilação:

```bash
mvn verify
```

> O comando executa testes unitários e de integração. Os testes de integração exigem Docker.

Para iniciar a aplicação durante o desenvolvimento:

```bash
mvn spring-boot:run
```

### Tipos de teste

| Tipo | Classes | Comando | Requisitos |
|---|---|---|---|
| Unitários | `*Test` | `mvn test` | Nenhum serviço externo |
| Integração | `*IT` | `mvn verify` | Docker |

Os testes de integração utilizam **Testcontainers com PostgreSQL real**, usando a imagem `postgres:16-alpine`, correspondente à versão definida no `docker-compose.yml`.

Um único contêiner é compartilhado pela suíte, e o banco é limpo antes de cada teste. As verificações de rede são simuladas para evitar tráfego externo durante a execução.

Sem Docker, os testes `*IT` são ignorados localmente. No CI, eles falham quando a variável `CI` está definida.

Para executar uma classe específica de integração:

```bash
mvn verify -Dit.test=DeviceApiIT
```

Para pular os testes unitários nesse comando:

```bash
mvn verify -Dit.test=DeviceApiIT \
  -Dtest=NaoExiste \
  -Dsurefire.failIfNoSpecifiedTests=false
```

Novos testes de integração devem estender:

```text
dev.orbnoc.support.IntegrationTestBase
```

### ✅ Qualidade no CI

O workflow `.github/workflows/ci.yml` roda, a cada push e pull request:

- **Formatação**: `mvn spotless:check` (corrija com `mvn spotless:apply`).
- **Build e testes**: `mvn verify`, com **gate de cobertura**: o build falha se a cobertura de linhas ficar abaixo de `jacoco.line.minimum` (no `pom.xml`). O relatório fica em `target/site/jacoco` e como artefato do CI; suba o piso aos poucos.
- **Vulnerabilidades**: OWASP Dependency-Check (falha com CVSS ≥ 7), semanal e na `main`. Precisa do segredo `NVD_API_KEY` no repositório; sem ele o job apenas avisa.
- **Imagem Docker**: build do jar em camadas e verificação de usuário não-root.
- **Dependabot**: Maven, GitHub Actions, Docker e Compose, semanalmente.

### 🔄 Migrações de banco

O schema é controlado só pelo Flyway. A `V1` está publicada e **não pode mais ser editada**: toda mudança vira `V2__descricao.sql`, `V3__...` e assim por diante. O teste `MigrationConventionsTest` garante nomes no padrão, versões sem buracos e hash fixo das migrações publicadas; ao publicar uma nova, registre o hash dela em `PUBLICADAS`.

### 📈 Métricas (Prometheus)

O Actuator roda numa porta de gestão separada (`MANAGEMENT_PORT`, padrão `9091`), que o compose **não publica**. Endpoints: `/actuator/health` (com probes), `/actuator/info` e `/actuator/prometheus`. Métricas próprias:

| Métrica | Descrição |
|---|---|
| `orbnoc_devices{status}` | dispositivos por status (online, offline, unknown) |
| `orbnoc_monitor_heartbeat_age_seconds` | idade do último ciclo do monitor |
| `orbnoc_monitor_last_round_devices` | dispositivos checados na última rodada |
| `orbnoc_probe_results_total{method,outcome}` | sondas por método e resultado (ok/fail) |
| `orbnoc_events_total{kind,severity}` | eventos gerados (quedas, recuperações, SLA...) |

Para subir um Prometheus com regras de alerta de exemplo: `docker compose --profile monitoring up -d` (UI em `http://127.0.0.1:9090`; arquivos em `ops/`).

### 🚀 Produção com Docker Compose

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml --profile https up -d
```

O arquivo `docker-compose.prod.yml` recusa subir sem `ENCRYPTION_KEY` e `PUBLIC_URL`, força cookie `Secure` e mantém demo, cadastro aberto e reset de senha desligados.

### 💾 Backup e restauração

O serviço `backup` do `docker-compose.yml` gera um dump do PostgreSQL (`pg_dump -Fc`) a cada `BACKUP_INTERVAL_HOURS` (padrão 24) no volume `backups`, com escrita atômica e rotação de `BACKUP_KEEP_DAYS` dias (padrão 14). Scripts em `ops/backup.sh` e `ops/restore-test.sh`.

```bash
# dumps existentes
docker compose exec backup ls -lh /backups
# restaura o dump mais recente num banco temporário e confere as tabelas e a contagem de usuários
docker compose exec backup sh /ops/restore-test.sh
```

O CI executa esse mesmo fluxo (job `backup-restore`). Copie os dumps para fora do host; detalhes em [SECURITY.md](SECURITY.md).

### 📁 Estrutura do Projeto

```text
src/main/java/dev/orbnoc/
├── core/           # Regras puras e testáveis
├── domain/         # Modelos de dados (POJOs simples, sem JPA)
├── repo/           # Repositórios com JdbcTemplate (SQL explícito)
├── service/        # Casos de uso, monitoramento e notificações
├── web/
│   ├── api/        # API REST
│   └── ui/         # Páginas Thymeleaf, gráficos SVG e mapa
└── ws/             # WebSocket

src/main/resources/
├── db/migration/   # Migrações Flyway
├── templates/      # Páginas e fragmentos Thymeleaf
└── static/         # CSS e JavaScript
```

Consulte o [Guia de Contribuição](CONTRIBUTING.md) para obter informações sobre como contribuir com o projeto.

---

## 📄 Licença

Este projeto está licenciado sob a **MIT License**. Consulte o arquivo [LICENSE](LICENSE) para obter mais informações.
