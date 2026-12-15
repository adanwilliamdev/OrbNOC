# Migração para o Spring Boot 4.1

**Situação:** migrado de 3.5.16 para **4.1.3** em 15/12/2026. A linha 3.5 teve o suporte aberto encerrado em
30/06/2026 e as correções de segurança do Spring Framework 6.2 e do Spring Security 6.5 passaram a ser só
comerciais. A 4.1 tem suporte aberto até 31/07/2027.

> A migração foi escrita sem acesso ao Maven Central nem ao Docker, ou seja, **ainda não foi compilada nem
> testada**. Valide numa branch própria: `mvn verify` (com Docker), `docker build .` e o CI. Os pontos que
> mais provavelmente precisam de ajuste estão em "O que conferir".

## O que mudou

| Área | Antes (3.5) | Agora (4.1) |
|---|---|---|
| Parent | `spring-boot-starter-parent` 3.5.16 | 4.1.3 |
| Web | `spring-boot-starter-web` | `spring-boot-starter-webmvc` (Tomcat 11, Servlet 6.1) |
| Flyway | `flyway-core` | `spring-boot-starter-flyway` (+ `flyway-database-postgresql`) |
| Métricas | `actuator` + `micrometer-registry-prometheus` | + `spring-boot-starter-micrometer-metrics` |
| Jackson | 2 (`com.fasterxml.jackson`) | 3 (`tools.jackson`); anotações continuam em `com.fasterxml.jackson.annotation` |
| `JsonProcessingException` | verificada (`IOException`) | `tools.jackson.core.JacksonException`, **não verificada** |
| Testes web | `@AutoConfigureMockMvc` em `...test.autoconfigure.web.servlet` | `org.springframework.boot.webmvc.test.autoconfigure` + `spring-boot-starter-webmvc-test` |
| Testcontainers | 1.21.4 fixo, `PostgreSQLContainer<?>` | 2.x gerenciado pelo Boot, `org.testcontainers.postgresql.PostgreSQLContainer` (sem genérico), artefatos `testcontainers-*` |
| Overrides de CVE | Tomcat, Jackson BOM, PostgreSQL, log4j, commons-lang3 | removidos: o BOM do Boot 4.1 traz as versões corrigidas |
| Supressões | Dependency-Check e Trivy | removidas (eram da linha 3.5) |

Outras mudanças: `spring.jackson.serialization.write-dates-as-timestamps` removida (no Jackson 3 o padrão já é
ISO-8601); `-DskipTests` trocado por `-Dmaven.test.skip=true` no Dockerfile e no job E2E, porque a 4.1 não
pula mais o processamento AOT dos testes com `-DskipTests`; `Notifier` agora captura `JacksonException`
(que deixou de ser `IOException`) ao ler a resposta do Telegram.

## O que conferir no primeiro `mvn verify`

1. **Compilação:** nomes de pacote do Boot 4 (`AutoConfigureMockMvc`, `PostgreSQLContainer`) vieram do guia
   oficial e de exemplos, não de compilação.
2. **JSON da API:** o Jackson 3 ordena propriedades em ordem alfabética por padrão e tem outros padrões
   novos. Confira os `*IT` que leem JSON e a tela (datas em ISO-8601, `snake_case`). Se algo divergir,
   `spring.jackson.use-jackson2-defaults=true` volta aos padrões antigos.
3. **Mensagens de erro de JSON inválido:** vêm do Jackson 3 e podem ter texto diferente do que algum teste espera.
4. **Prometheus:** `GET :9091/actuator/prometheus` precisa continuar respondendo (conferir o starter de métricas).
5. **Argon2:** `Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8()` (Spring Security 7) precisa continuar
   gerando hashes compatíveis com os já gravados; os testes de login cobrem isso.
6. **Cobertura:** os pisos do JaCoCo (global e `core`) podem precisar de ajuste fino.
7. **Varreduras:** rode o Dependency-Check e o Trivy; sem supressões, qualquer CVE nova aparece.

Referência oficial: [Spring Boot 4.0 Migration Guide](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide).
