# OrbNOC

<p align="center">
  <img src="docs/img/OrbNOC_capa.png" alt="OrbNOC" width="720">
</p>

<p align="center">
  Monitoramento de redes e serviços em tempo real, auto-hospedado.
</p>

<p align="center">
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-orange">
  <img alt="Spring Boot 4.1" src="https://img.shields.io/badge/Spring%20Boot-4.1-6db33f">
  <img alt="PostgreSQL 16" src="https://img.shields.io/badge/PostgreSQL-16-336791">
  <img alt="Licença AGPL-3.0" src="https://img.shields.io/badge/Licen%C3%A7a-AGPL--3.0-blue">
</p>

O OrbNOC acompanha a disponibilidade e a latência de roteadores, switches, servidores e serviços, avisa quando algo muda e gera relatórios de SLA.

## Sumário

- [Recursos](#recursos)
- [Início rápido](#início-rápido)
- [Configuração](#configuração)
- [Arquitetura](#arquitetura)
- [Segurança](#segurança)
- [Documentação](#documentação)
- [Licença](#licença)

## Recursos

### Monitoramento

- Checagens ICMP, TCP, HTTP, HTTPS, certificado SSL, DNS e SNMP v2c (`sysUpTime`).
- Offline somente após o número configurado de falhas, com nova checagem rápida para confirmar.
- Grupos, dependências entre dispositivos e pausa de monitores.
- Importação e exportação em CSV.

### Visualização

- Painel, mapa de rede e wallboard atualizados via WebSocket.
- Página de detalhes com latência, perda, incidentes e eventos.
- Páginas públicas de status por grupo, sem expor hosts.
- Relatórios de SLA de 24 horas, 7 dias e 30 dias, com exportação em CSV e Excel e versão para impressão.
- Ferramentas de ping, traceroute, DNS e teste de portas.

### Alertas

- Queda, recuperação, latência acima do limite e certificado perto de vencer.
- Telegram, webhook (Slack, Discord ou JSON) e e-mail agrupado. Para o e-mail, o administrador configura o SMTP (`SMTP_*`, com TLS obrigatório) e cada usuário informa o destinatário.
- Lembrete de queda persistente em um canal à escolha.
- Silenciamento avulso e janelas de manutenção semanais, excluídos do SLA.

### Acesso

- Perfis de administrador e usuário, com isolamento dos monitores de cada um.
- Verificação em duas etapas (TOTP) opcional.

## Telas

<!-- telas:inicio -->
> As imagens abaixo são pré-visualizações geradas a partir dos templates e do CSS do projeto, com dados fictícios. Para capturar todas as telas da aplicação em execução, rode `E2E_PASSWORD='sua-senha' node e2e/capturar-telas.js`.

### Login

![Login](docs/img/telas/login.png)

### Usuários

![Usuários](docs/img/telas/usuarios.png)
<!-- telas:fim -->

## Início rápido

Requisito: Docker com Docker Compose.

```bash
git clone https://github.com/adanwilliamdev/OrbNOC.git
cd OrbNOC
cp .env.example .env
```

Defina no `.env` pelo menos `POSTGRES_PASSWORD`, `JWT_SECRET` e `ADMIN_PASSWORD`. Para gerar um segredo forte, use `openssl rand -base64 48`.

```bash
docker compose up -d --build
```

Acesse http://localhost:8080 e entre com as credenciais de administrador do `.env`.

### HTTPS

Com um domínio apontado para o servidor, configure:

```dotenv
SITE_ADDRESS=noc.exemplo.com
PUBLIC_URL=https://noc.exemplo.com
COOKIE_SECURE=true
```

```bash
docker compose --profile https up -d
```

Para ambientes expostos, veja [Produção](docs/OPERACAO.md#produção-com-docker-compose).

## Configuração

A configuração é feita por variáveis de ambiente. A lista completa está em [`.env.example`](.env.example).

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

## Arquitetura

Um único serviço Spring Boot atende a API REST, renderiza as páginas, mantém o WebSocket e executa o monitor em segundo plano, usando threads virtuais para as checagens concorrentes.

```text
Navegador ── HTTP/WebSocket ──► OrbNOC (Spring Boot) ── JDBC ──► PostgreSQL
                                      │
                                      └── Monitor ── checagens ──► Alvos
```

| Camada | Tecnologia |
|---|---|
| Backend | Java 21, Spring Boot 4.1, Spring JDBC |
| Interface | Thymeleaf, CSS e JavaScript sem dependências |
| Dados | PostgreSQL 16, Flyway |
| Segurança | Argon2, HS256, AES-256-GCM |
| Observabilidade | Actuator, Micrometer, Prometheus |
| Infraestrutura | Docker Compose, Caddy |

## Segurança

- Senhas com Argon2, limite de tentativas de login e sessões revogáveis.
- Proteção CSRF por origem, CSP e HSTS em produção.
- Validação dos alvos monitorados e segredos cifrados no banco, com rotação de chaves.

Em instalações expostas à internet, restrinja o acesso por VPN, lista de IPs ou autenticação no proxy. Os detalhes estão em [Segurança](docs/SEGURANCA.md). Para reportar uma vulnerabilidade, consulte a [Política de Segurança](SECURITY.md).

## Documentação

| Documento | Conteúdo |
|---|---|
| [Operação](docs/OPERACAO.md) | Produção, backup, métricas e atualizações |
| [Referência](docs/REFERENCIA.md) | Tipos de checagem, webhook e entrega de notificações |
| [Desenvolvimento](docs/DESENVOLVIMENTO.md) | Execução local, testes, CI e estrutura do código |
| [Segurança](docs/SEGURANCA.md) | Modelo de segurança |
| [Roadmap](docs/ROADMAP.md) | Próximos passos e limitações conhecidas |
| [Contribuição](CONTRIBUTING.md) | Como colaborar |

## Licença

Distribuído sob a [GNU AGPL v3.0](LICENSE) (`AGPL-3.0-only`). Quem modificar o OrbNOC e o oferecer a usuários pela rede precisa disponibilizar a eles o código-fonte modificado. Veja também o [NOTICE](NOTICE).
