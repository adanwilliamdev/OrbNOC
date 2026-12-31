# OrbNOC — Monitoramento de Redes em Tempo Real

<p align="center">
  <img src="docs/img/OrbNOC_capa.png" alt="OrbNOC" width="720">
</p>

<p align="center">
  Plataforma de monitoramento de redes em tempo real, com backend em Java e interface web em Thymeleaf, CSS e JavaScript.
</p>

<p align="center">
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-orange">
  <img alt="Spring Boot 4.1" src="https://img.shields.io/badge/Spring%20Boot-4.1-6db33f">
  <img alt="PostgreSQL 16" src="https://img.shields.io/badge/PostgreSQL-16-336791">
  <img alt="Licença AGPL-3.0" src="https://img.shields.io/badge/Licen%C3%A7a-AGPL--3.0-blue">
</p>

---

## 📡 Sobre o Projeto

O OrbNOC é uma plataforma de monitoramento de infraestrutura de rede que acompanha a disponibilidade e a latência de roteadores, switches, servidores e serviços.

Com atualização em tempo real, alertas automatizados e relatórios de SLA, a aplicação permite identificar indisponibilidades, acompanhar métricas e centralizar a visibilidade operacional em um único painel.

## 🖼️ Telas

<!-- telas:inicio -->
> As imagens abaixo são pré-visualizações geradas a partir dos templates e do CSS do projeto, com dados fictícios. Para capturar todas as telas da aplicação em execução, rode `E2E_PASSWORD='sua-senha' node e2e/capturar-telas.js`.

### Login

![Login](docs/img/telas/login.png)

### Usuários

![Usuários](docs/img/telas/usuarios.png)
<!-- telas:fim -->

## ✨ Recursos

- **Monitoramento contínuo:** sete tipos de checagem (ICMP, TCP, HTTP, HTTPS, certificado SSL, DNS e SNMP), com intervalos configuráveis e limite de falhas por monitor. Um alvo só é marcado como offline após um número configurado de falhas consecutivas, reduzindo falsos alarmes. Veja [Tipos de checagem](#-tipos-de-checagem).
- **Atualização em tempo real:** painel, mapa e wallboard atualizados via WebSocket, sem recarregar a página.
- **Alertas inteligentes:** notificações de queda, recuperação, latência acima do limite de SLA e certificado perto de vencer, com confirmação de leitura e envio opcional por Telegram e por webhook (Slack, Discord ou JSON genérico). Tokens, URLs de webhook e comunidades SNMP são armazenados de forma criptografada.
- **Incidentes:** cada queda vira um incidente com início, fim e duração, na página `/incidents`.
- **Grupos:** cada monitor pode pertencer a um grupo (ex.: "Produção", "Filial SP"), exibido no painel e incluído na busca.
- **Mapa de rede:** visualizações hierárquica, radial e em grade, com zoom e movimentação.
- **Relatórios de SLA:** análises de 24 horas, 7 dias e 30 dias, com exportação para CSV e Excel e versão para impressão.
- **Diagnóstico de rede:** ferramentas de ping, traceroute, consulta DNS e teste de portas executadas pelo servidor.
- **Wallboard para NOC:** painel em tela cheia, ideal para monitores e TVs de centros de operações.
- **Painel por grupo:** totais de online, offline e desconhecido por grupo, com o filtro na URL (`/?grupo=Filial+SP`, também em `/wallboard`).
- **E-mail:** com o SMTP configurado no `.env` (`SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_FROM`, `SMTP_SECURITY`), cada usuário informa só o destinatário. TLS obrigatório; alertas agrupados (no máximo um e-mail por usuário a cada `SMTP_DIGEST_SECONDS`, padrão 300).
- **Manutenção recorrente:** janelas semanais por dispositivo ou grupo, com fuso horário, na página `/maintenance`. O período fica fora do SLA e, se o host continuar fora depois dele, um novo alerta é enviado.
- **Verificação em duas etapas opcional:** TOTP com códigos de recuperação, na página `/security`.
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
| Backend | Spring Boot 4.1 (Spring Framework 7, Jackson 3, Tomcat 11), Spring MVC, Spring JDBC (`JdbcTemplate`) |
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
| `ADMIN_FORCE_RESET` | `false` | Redefine a senha de um administrador existente. |
| `AUTH_CACHE_SECONDS` | `5` | Cache do usuário/sessão por requisição (0 = desligado). Revogações de outra réplica levam até este tempo para valer. |
| `REGISTRATION_ENABLED` | `false` | Habilita o cadastro de usuários pela tela de login. |
| `PUBLIC_URL` | `http://localhost:8080` | URL pública da aplicação. |
| `EXTRA_ORIGINS` | — | Origens adicionais permitidas nas requisições que alteram estado. |
| `COOKIE_SECURE` | `auto` (`true` em produção); no `docker-compose.yml`, `false` | Restringe o envio do cookie a conexões HTTPS. |
| `LOGIN_MAX_ATTEMPTS` | `8` | Falhas de login permitidas por IP e usuário dentro da janela. |
| `LOGIN_WINDOW_SECONDS` | `900` | Duração da janela de tentativas de login. |
| `USER_ALLOWED_CIDRS` | Vazio | Redes privadas que usuários comuns podem monitorar (vazio = sem restrição extra). |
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

**Medindo boot e memória.** Os números dependem do hardware e do `JAVA_OPTS`, por isso o repositório não
publica uma tabela fixa. Com o PostgreSQL e as variáveis de ambiente de sempre:

```bash
mvn -DskipTests package
sh ops/measure-boot.sh target/orbnoc.jar 5   # boot e RSS, mediana de 5 rodadas
```

Ao comparar versões, rode as duas no mesmo equipamento e com o mesmo `JAVA_OPTS`.

### ⬆️ Atualizando de uma versão com 2FA

A migração `V7` roda automaticamente na inicialização e **apaga** os segredos TOTP e os códigos de recuperação. Faça um backup do banco antes e não mantenha réplicas da versão antiga rodando durante a atualização. A `V13` traz o recurso de volta, desativado: quem usava precisa cadastrar de novo.

### ⬆️ Atualizando: comunidades SNMP cifradas

A migração `V10` e a primeira inicialização cifram as comunidades SNMP já gravadas (com `ENCRYPTION_KEY`). Faça backup antes e não mantenha réplicas da versão antiga rodando durante a atualização: elas enviariam o texto cifrado como comunidade. Voltar à versão anterior exige restaurar o backup ou regravar as comunidades.

### Recuperação de acesso administrativo

1. Defina `ADMIN_PASSWORD` com a nova senha.
2. Configure `ADMIN_FORCE_RESET=true`.
3. Reinicie o serviço.
4. Após recuperar o acesso, remova `ADMIN_FORCE_RESET` ou redefina-o para `false` e reinicie novamente.

---

## 🛡️ Segurança

Resumo (o detalhe completo está em [docs/SEGURANCA.md](docs/SEGURANCA.md)):

- Senhas com Argon2, limite de tentativas (compartilhado no PostgreSQL), sessões revogáveis. A verificação em duas etapas é opcional, por usuário. Em instalações expostas à internet, restrinja o acesso por VPN, lista de IPs ou autenticação no proxy.
- Proteção CSRF por origem, CSP, `X-Frame-Options`, `nosniff` e HSTS em produção.
- Alvos validados (loopback, link-local, metadados de nuvem e reservados bloqueados; redes privadas configuráveis) e comandos de diagnóstico sem shell.
- Segredos no banco cifrados, com rotação de chaves.

Para reportar uma vulnerabilidade, veja a [Política de Segurança](SECURITY.md).

---

### 🔎 Tipos de checagem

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

### 🔔 Webhook de alertas

`GET | PUT | DELETE /api/alerts/webhook` (botão "Webhook" no painel). O `PUT` recebe `enabled`, `url` e `flavor` (`slack`, `discord` ou `generic`) e envia uma mensagem de teste ao ativar. A URL passa pela mesma política de alvos dos monitores, é guardada cifrada e nunca é devolvida pela API. O formato `generic` envia JSON estruturado:

```json
{"source": "orbnoc", "kind": "offline", "severity": "error", "message": "...", "text": "...",
 "device": {"id": 1, "name": "Roteador", "host": "10.0.0.1", "check_type": "icmp", "status": "offline", "group": null},
 "timestamp": "2026-12-13T12:00:00Z"}
```

Métrica: `orbnoc_webhook_notifications_total{outcome}` (ok, failed, undecryptable).

### Entrega das notificações (fila no banco)

O evento e a intenção de notificar são gravados **na mesma transação** (`events.notify_pending`, migração V6). Quem entrega é o `NotificationDispatcher`: reserva lotes da fila com `FOR UPDATE SKIP LOCKED`, envia ao Telegram e ao webhook e só então marca o evento como concluído (`notified_at`). Consequências:

- Se o processo cair entre gravar o evento e enviar o alerta, nada se perde: a reserva expira (5 min) e o evento é entregue na próxima subida. A garantia é *pelo menos uma vez*; nesse caso raro o mesmo alerta pode chegar duplicado.
- O destino do Telegram e o webhook de cada usuário são carregados uma vez por lote, não uma vez por evento (importante numa queda em massa).
- Uma falha definitiva (após `NOTIFICATION_ATTEMPTS` tentativas) encerra o evento e fica no log e na métrica; um destino quebrado não trava os demais alertas.
- Eventos de dispositivos em manutenção, ou cujo pai na topologia já está offline, continuam registrados mas não notificam (`orbnoc_notifications_total{outcome="suppressed"}`). Eventos pendentes há mais de 24 h são descartados sem envio (`outcome="expired"`).
- A checagem manual (`POST /api/devices/{id}/ping`) usa o mesmo caminho, então também respeita manutenção e supressão por dependência.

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

O workflow `.github/workflows/ci.yml` roda a cada push e pull request:

- **Formatação**: `mvn spotless:check` (corrija com `mvn spotless:apply`).
- **Build e testes**: `mvn verify`, com **gate de cobertura** (JaCoCo): piso global `jacoco.line.minimum` e piso próprio para `dev.orbnoc.core` (`jacoco.core.line.minimum`, hoje 63%), ambos no `pom.xml`. O resumo do job mostra a cobertura por pacote; suba os pisos aos poucos e nunca reduza sem justificar.
- **Frontend**: ESLint com todas as regras como erro e `--max-warnings 0`, testes unitários de `live.js` (Node + jsdom) e E2E com Playwright contra o jar e um PostgreSQL de verdade.
- **Vulnerabilidades**: OWASP Dependency-Check (falha com CVSS ≥ 7), semanal e na `main`. Precisa do segredo `NVD_API_KEY`; **sem ele o job falha** (nunca fica verde sem varrer).
- **Actions fixadas por SHA**: `sh ops/pin-actions.sh` resolve os `TODO(sha)`; o job `actions-pinadas` confere (`--check`).
- **Imagem Docker**: build do jar em camadas, usuário não-root, SBOM e Trivy.
- **Dependabot**: Maven, GitHub Actions, Docker e Compose, semanalmente.

### 🖥️ Testes do frontend

```bash
npm ci
npm run lint   # ESLint (erro em qualquer aviso)
npm test       # testes unitários de live.js (morph, filtros, api, toasts...), sem navegador
```

O E2E (`e2e/`) precisa da aplicação rodando e do admin criado por `ADMIN_USERNAME`/`ADMIN_PASSWORD`:

```bash
npx playwright install chromium
E2E_BASE_URL=http://localhost:8080 E2E_USER=admin E2E_PASSWORD='sua-senha' npm run e2e
```

### 📦 Cache dos assets estáticos

CSS e JS são servidos com hash do conteúdo na URL (`/css/app-<hash>.css`) e `Cache-Control: max-age=31536000`. Depois de um deploy a URL muda, então ninguém fica com JS antigo. Nos templates, use sempre `th:href="@{/css/...}"` / `th:src="@{/js/...}"`; um caminho fixo (`href="/css/app.css"`) perde o hash.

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

Para subir o Prometheus e o Alertmanager: `docker compose --profile monitoring up -d` (UI em `http://127.0.0.1:9090`; arquivos em `ops/`). Antes, defina no `.env` ao menos um destino: `ALERT_TELEGRAM_BOT_TOKEN` e `ALERT_TELEGRAM_CHAT_ID`, `ALERT_SLACK_WEBHOOK_URL`, `ALERT_DISCORD_WEBHOOK_URL` ou `ALERT_WEBHOOK_URL`; sem isso o Alertmanager não sobe. Como ele roda no mesmo servidor, a queda da máquina inteira só é percebida por um verificador externo apontado para `/health`.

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

O CI executa esse mesmo fluxo (job `backup-restore`).

#### Cópia fora do servidor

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

tests/              # testes unitários do frontend (node:test + jsdom)
e2e/                # testes E2E (Playwright)
docs/               # roadmap, segurança e guias de migração
ops/                # backup, restauração, pin de actions e medição de boot
```

Consulte o [Guia de Contribuição](CONTRIBUTING.md) para obter informações sobre como contribuir com o projeto.

---

## 📄 Licença

Este projeto está licenciado sob a **GNU AGPL v3.0** (`AGPL-3.0-only`). Quem modificar o OrbNOC e o oferecer a usuários pela rede precisa disponibilizar a eles o código-fonte modificado. Consulte [LICENSE](LICENSE) e [NOTICE](NOTICE).
