# Desenvolvimento

Execução local, testes e padrões do projeto. Voltar ao [README](../README.md).

## Execução sem Docker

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

## Testes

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

## Qualidade no CI

O workflow `.github/workflows/ci.yml` roda a cada push e pull request:

- **Formatação**: `mvn spotless:check` (corrija com `mvn spotless:apply`).
- **Build e testes**: `mvn verify`, com **gate de cobertura** (JaCoCo): piso global `jacoco.line.minimum` e piso próprio para `dev.orbnoc.core` (`jacoco.core.line.minimum`, hoje 63%), ambos no `pom.xml`. O resumo do job mostra a cobertura por pacote; suba os pisos aos poucos e nunca reduza sem justificar.
- **Frontend**: ESLint com todas as regras como erro e `--max-warnings 0`, testes unitários de `live.js` (Node + jsdom) e E2E com Playwright contra o jar e um PostgreSQL de verdade.
- **Vulnerabilidades**: OWASP Dependency-Check (falha com CVSS ≥ 7), semanal e na `main`. Precisa do segredo `NVD_API_KEY`; **sem ele o job falha** (nunca fica verde sem varrer).
- **Actions fixadas por SHA**: `sh ops/pin-actions.sh` resolve os `TODO(sha)`; o job `actions-pinadas` confere (`--check`).
- **Imagem Docker**: build do jar em camadas, usuário não-root, SBOM e Trivy.
- **Dependabot**: Maven, GitHub Actions, Docker e Compose, semanalmente.

## Testes do frontend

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

## Cache dos arquivos estáticos

CSS e JS são servidos com hash do conteúdo na URL (`/css/app-<hash>.css`) e `Cache-Control: max-age=31536000`. Depois de um deploy a URL muda, então ninguém fica com JS antigo. Nos templates, use sempre `th:href="@{/css/...}"` / `th:src="@{/js/...}"`; um caminho fixo (`href="/css/app.css"`) perde o hash.

## Migrações de banco

O schema é controlado só pelo Flyway. A `V1` está publicada e **não pode mais ser editada**: toda mudança vira `V2__descricao.sql`, `V3__...` e assim por diante. O teste `MigrationConventionsTest` garante nomes no padrão, versões sem buracos e hash fixo das migrações publicadas; ao publicar uma nova, registre o hash dela em `PUBLICADAS`.

## Decisões de desempenho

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

## Estrutura do projeto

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
