# multi-tenant-saas-api

> **Português (BR)** | **[English version below](#english-version)**

API SaaS multi-tenant em Java 17 + Spring Boot 3.5 multi-módulo para demonstrar **isolamento rigoroso de dados por tenant** (Hibernate Filter + AOP + Specifications + validação de `X-Tenant-Id`), **autenticação JWT HMAC-SHA256 com RBAC hierárquico** (`OWNER`, `ADMIN`, `MEMBER`), **cotas com trava pessimista e rate limiting por plano/IP/conta** (`FREE`, `PRO`, `ENTERPRISE`), **auditoria imutável** e **exportação + anonimização LGPD**, com **51 testes 100% offline** (H2 em modo PostgreSQL + Flyway).

## Arquitetura

```mermaid
flowchart LR
    Client["Cliente / API Caller"] -->|Bearer JWT + opcional X-Tenant-Id| AuthFilter["JwtTenantAuthFilter\nValida JWT + usuário ativo + TenantContext"]
    AuthFilter --> RateFilter["TenantRateLimitFilter\nJanela deslizante por plano"]
    RateFilter --> Controllers["REST Controllers\nAuth / Projects / Membership / TenantAdmin"]
    Controllers --> Services["Application Services\nRBAC + Cotas + Auditoria"]
    Services --> Aspect["TenantFilterAspect (AOP)\nHabilita Hibernate Filter tenantFilter"]
    Aspect --> Repo["Spring Data JPA + Specifications\nFiltro explícito por tenant_id"]
    Repo --> DB[("H2 PostgreSQL mode / PostgreSQL\nFlyway V1")]
```

## Módulos

| Módulo | Responsabilidade |
| --- | --- |
| `tenant-core` | `TenantContext` (`ThreadLocal` com `Scope` `AutoCloseable`), `JwtTokenService` (HMAC-SHA256 com validação de entropia ≥32 bytes e `iss`), `PasswordPolicy` (BCrypt + limite de 72 bytes UTF-8 + hash dummy), `TenantRole`/`TenantPermission`, `PlanTier` e `TenantRateLimiter` |
| `tenant-persistence` | Entidades JPA (`TenantEntity`, `UserEntity`, `ProjectEntity`, `InvitationEntity`, `AuditLogEntity`), `TenantScopedEntity` com `@FilterDef`/`@Filter`, `TenantHibernateFilterManager`, `TenantFilterAspect`, `TenantSpecifications`, repositórios e migração Flyway `V1__init_schema.sql` |
| `saas-api` | Aplicação Spring Boot 3.5, filtros de autenticação e rate limit, controllers REST, tratamento padronizado RFC 7807 (`ProblemDetail`), OpenAPI/Swagger, Actuator e 32 testes de integração/segurança |

## Controles de segurança e isolamento

- **Defesa em profundidade contra vazamento cross-tenant (IDOR):** além do `TenantFilterAspect` habilitar o filtro Hibernate `tenantFilter` em toda transação quando há `TenantContext`, todas as queries de leitura, atualização, exclusão e listagem aplicam `tenantId` explicitamente (via métodos `findByIdAndTenantId*` e `TenantSpecifications`). Um recurso de outro tenant responde `404 Not Found` (sem confirmar existência).
- **Cabeçalho `X-Tenant-Id` opcional:** se enviado, deve coincidir com o `tenantId` do JWT; caso contrário, retorna `403 Forbidden` (`TENANT_MISMATCH`).
- **Verificação viva no banco por requisição:** `JwtTenantAuthFilter` recarrega o usuário ativo no banco, garantindo que desativação ou rebaixamento de papel (`ADMIN -> MEMBER`) tenham efeito imediato mesmo com JWT ainda dentro do TTL.
- **RBAC hierárquico sem escalonamento de privilégio:** `ADMIN` pode convidar apenas `MEMBER` (nunca `OWNER`), alteração de papel e anonimização são exclusivas de `OWNER`, e o sistema impede rebaixar ou anonimizar o último `OWNER` ativo (`409 Conflict`).
- **Cotas com lock pessimista e Rate Limiting em duas camadas:** `FREE` (3 projetos, 3 membros incluindo convites pendentes, 60 req/min), `PRO` (25 / 20 / 300), `ENTERPRISE` (500 / 200 / 1200). Criação de projetos e convites adquire `PESSIMISTIC_WRITE` na linha do tenant para eliminar corridas na cota (`422 Unprocessable Entity`). O rate limiter por tenant usa evição LRU quando o teto de memória é atingido (evitando negação por registro em massa), e os endpoints públicos (`/auth/login`, `/auth/register-tenant`, `/invitations/accept`) possuem limite próprio por IP (20 req/min) e por conta `slug+email` no login (10 req/min), retornando `429 Too Many Requests` com `Retry-After`.
- **Concorrência otimista + Soft Delete:** `ProjectEntity` usa `@Version` com headers `ETag` e `If-Match` opcional (`409 Conflict` quando `If-Match` ou `expectedVersion` está desatualizado) e `active_code_key` para permitir reuso do `code` após soft delete.
- **Auditoria imutável e LGPD (exportação + anonimização):** toda operação sensível grava `AuditLogEntity` (`updatable = false`); `POST /api/v1/tenant/export` (exclusivo de `OWNER`) exporta membros, projetos, convites e logs do próprio tenant; `POST /api/v1/members/{id}/anonymize` (exclusivo de `OWNER`) desativa o membro, substitui o e-mail por `anon-<id>@redacted.local` e invalida o token imediatamente.

## ADRs curtos

- **ADR-01 — Isolamento em camada dupla (Hibernate Filter + predicado explícito):** confiar apenas no Hibernate Filter deixa brechas em operações por chave primária (`EntityManager.find`) ou queries nativas. Combinar o filtro automático por AOP com predicados explícitos `tenantId` nos repositórios/Specifications elimina IDOR em todas as rotas.
- **ADR-02 — Validação de usuário vivo em cada requisição:** embora JWT seja stateless, rebaixamento de papel ou revogação de acesso em ambientes B2B não pode esperar a expiração do token. A consulta por `(userId, tenantId)` é indexada e garante efeito imediato.
- **ADR-03 — Convites com token opaco armazenado apenas como SHA-256:** o token bruto é devolvido uma única vez na criação do convite e jamais persistido em texto plano.
- **ADR-04 — H2 em modo PostgreSQL + Flyway como padrão offline:** permite executar todos os 48 testes e a demonstração local sem Docker, mantendo compatibilidade direta com PostgreSQL via variáveis `DB_URL`, `DB_USER` e `DB_PASSWORD`.

## Principais endpoints

| Método | Rota | Acesso | Descrição |
| --- | --- | --- | --- |
| `POST` | `/api/v1/auth/register-tenant` | Público | Cria tenant (`FREE`) e usuário `OWNER`, retorna JWT |
| `POST` | `/api/v1/auth/login` | Público | Autentica usuário no tenant (`slug` + `email` + `password`) |
| `POST` | `/api/v1/invitations/accept` | Público | Aceita convite com token opaco e define senha |
| `POST/GET` | `/api/v1/projects` | `MEMBER+` | Cria projeto (respeitando cota) e lista com paginação/busca/ordenação |
| `GET/PUT/DELETE` | `/api/v1/projects/{id}` | `MEMBER+` (`DELETE`: `ADMIN+`) | Detalha com `ETag`, atualiza com `If-Match`, soft-delete |
| `GET` | `/api/v1/members` | `MEMBER+` | Lista membros do tenant |
| `PATCH` | `/api/v1/members/{id}/role` | `OWNER` | Altera papel do membro (protege último `OWNER`) |
| `POST` | `/api/v1/members/{id}/anonymize` | `OWNER` | Anonimiza e desativa membro (LGPD; protege último `OWNER`) |
| `POST/GET` | `/api/v1/invitations` | `ADMIN+` | Convida membro (respeitando cota e hierarquia) e lista convites |
| `GET/PUT` | `/api/v1/tenant/plan` | `GET`: `MEMBER+`, `PUT`: `OWNER` | Consulta uso vs cota e altera plano (`FREE`/`PRO`/`ENTERPRISE`) |
| `GET` | `/api/v1/tenant/audit-logs` | `ADMIN+` | Lista trilha de auditoria imutável (filtro por `action`) |
| `POST` | `/api/v1/tenant/export` | `OWNER` | Exportação completa do tenant em JSON (LGPD) |

## Como rodar os testes (100% offline)

Requer JDK 17+ (testado com JDK 21 e `--release 17`):

```powershell
.\mvnw.cmd clean verify
```

```bash
./mvnw clean verify
```

Total: **51 testes** (`tenant-core`: 11, `tenant-persistence`: 5, `saas-api`: 35), 0 falhas.

## Exemplos em PowerShell 5.1 (executados localmente)

Após `.\mvnw.cmd clean package -DskipTests`, gere um segredo JWT de 32 bytes e suba a API:

```powershell
$bytes = New-Object byte[] 32
[System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
$env:JWT_SECRET = [Convert]::ToBase64String($bytes)
java -jar .\saas-api\target\saas-api-1.0.0.jar
```

Em outro terminal PowerShell 5.1:

```powershell
# 1. Registrar dois tenants independentes (A e B)
$regA = Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/auth/register-tenant" `
  -ContentType "application/json" `
  -Body (@{ tenantSlug = "acme-demo"; tenantName = "Acme Demo"; ownerEmail = "owner@acme.demo"; password = "StrongPassword123!" } | ConvertTo-Json)

$regB = Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/auth/register-tenant" `
  -ContentType "application/json" `
  -Body (@{ tenantSlug = "beta-demo"; tenantName = "Beta Demo"; ownerEmail = "owner@beta.demo"; password = "StrongPassword123!" } | ConvertTo-Json)

$hdrA = @{ Authorization = "Bearer $($regA.accessToken)" }
$hdrB = @{ Authorization = "Bearer $($regB.accessToken)" }

# 2. Criar projeto no Tenant A
$proj = Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/projects" `
  -Headers $hdrA -ContentType "application/json" `
  -Body (@{ code = "CORE-01"; name = "Core Platform"; description = "Multi-tenant backbone" } | ConvertTo-Json)

# 3. Tentativa de IDOR pelo Tenant B -> retorna 404 Not Found
Invoke-RestMethod -Uri "http://localhost:8080/api/v1/projects/$($proj.id)" -Headers $hdrB

# 4. Atualizar com controle otimista (If-Match)
$hdrAUpdate = @{ Authorization = "Bearer $($regA.accessToken)"; "If-Match" = "`"$($proj.version)`"" }
Invoke-RestMethod -Method Put -Uri "http://localhost:8080/api/v1/projects/$($proj.id)" `
  -Headers $hdrAUpdate -ContentType "application/json" `
  -Body (@{ name = "Core Platform v2"; description = "Updated with ETag" } | ConvertTo-Json)

# 5. Upgrade para PRO e exportacao LGPD
Invoke-RestMethod -Method Put -Uri "http://localhost:8080/api/v1/tenant/plan" `
  -Headers $hdrA -ContentType "application/json" -Body (@{ planTier = "PRO" } | ConvertTo-Json)
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/tenant/export" -Headers $hdrA
```

## Limitações honestas

- **Escopo da LGPD:** a API cobre exportação JSON completa do tenant (`POST /api/v1/tenant/export`) e anonimização de membro na tabela `users` (`POST /api/v1/members/{id}/anonymize`). A trilha `audit_logs` é estritamente imutável (e-mails históricos em `actor_email`/`details_json` não são reescritos), sem política automática de retenção/expurgo, e a exclusão física de tenant inteiro está fora do escopo.
- **Controle otimista opcional no `PUT /api/v1/projects/{id}`:** a checagem de versão ocorre quando o cliente envia `If-Match` ou `expectedVersion`; sem ambos, a atualização sobrescreve o estado atual.
- **Rate limiter em memória por instância:** `TenantRateLimiter` e `KeyedRateLimiter` mantêm janelas deslizantes em memória (`ConcurrentHashMap` com evição LRU). Em deploy com múltiplas réplicas, devem ser migrados para Redis.
- **Sem revogação/logout explícito de JWT:** o token expira pelo TTL padrão (1 h), mitigado pela consulta ao usuário ativo no banco em cada requisição.
- **Banco padrão em memória (H2):** o perfil padrão usa H2 em modo PostgreSQL para execução imediata; para persistência real em PostgreSQL, configure `DB_URL`, `DB_USER` e `DB_PASSWORD` (e adicione o driver `org.postgresql:postgresql` em produção).
- **Envio de e-mail fora de escopo:** `POST /api/v1/invitations` retorna `invitationToken` na resposta para facilitar testes e integração; em produção esse token seria enviado por um serviço de e-mail transacional.

---

<a id="english-version"></a>

# English Version

Multi-module Java 17 + Spring Boot 3.5 **Multi-Tenant SaaS API** demonstrating strict tenant data isolation (Hibernate Filter + AOP + Specifications + `X-Tenant-Id` verification), HMAC-SHA256 JWT authentication with hierarchical RBAC (`OWNER`, `ADMIN`, `MEMBER`), plan-based quotas and per-tenant sliding-window rate limiting (`FREE`, `PRO`, `ENTERPRISE`), immutable audit trail, and LGPD full-tenant JSON export — backed by **48 100% offline tests** (H2 in PostgreSQL mode + Flyway).

## Modules

- **`tenant-core`**: `TenantContext` (`AutoCloseable` `ThreadLocal` scope), `JwtTokenService` (HMAC-SHA256, ≥32-byte entropy check, issuer validation), `PasswordPolicy` (BCrypt, 72 UTF-8 byte limit, dummy hash timing defense), `TenantRole`/`TenantPermission`, `PlanTier`, `TenantRateLimiter`.
- **`tenant-persistence`**: JPA entities with `TenantScopedEntity` (`@FilterDef`/`@Filter`), `TenantHibernateFilterManager`, `TenantFilterAspect`, `TenantSpecifications`, repositories, and Flyway `V1__init_schema.sql`.
- **`saas-api`**: Spring Boot 3.5 web/security layer, `JwtTenantAuthFilter` (live active-user & role lookup per request), `TenantRateLimitFilter`, REST controllers, RFC 7807 `ProblemDetail` error handling, OpenAPI/Swagger, Actuator, and 32 integration/security tests.

## Running Tests (100% Offline)

Requires JDK 17+ (verified with JDK 21 targeting `--release 17`):

```bash
./mvnw clean verify
```

Total: **51 tests** (`tenant-core`: 11, `tenant-persistence`: 5, `saas-api`: 35), 0 failures.

## Honest Limitations

- **LGPD scope:** covers full-tenant JSON export (`POST /api/v1/tenant/export`) and member anonymization (`POST /api/v1/members/{id}/anonymize`). Immutable `audit_logs` retain historical emails without automated retention/purging, and full tenant erasure is out of scope.
- **Optional optimistic check on `PUT /api/v1/projects/{id}`:** enforced when `If-Match` or `expectedVersion` is provided.
- **Single-instance in-memory rate limiters:** `TenantRateLimiter` and `KeyedRateLimiter` use LRU-bounded in-memory sliding windows; multi-replica deployments require Redis.
- **Default in-memory H2 database:** runs in PostgreSQL compatibility mode with Flyway; configure `DB_URL`/`DB_USER`/`DB_PASSWORD` for external databases.
- **Invitation delivery:** `POST /api/v1/invitations` returns the raw opaque token once in the response body (only its SHA-256 hash is persisted); production deployments should dispatch it via email.
