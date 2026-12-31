# openfinance-lab

Ecossistema de **Open Finance simulado**, construído com Java e Spring Boot: dois bancos fictícios, um servidor de autorização que controla o consentimento do cliente, um agregador financeiro e um assistente de IA que **só acessa dados com consentimento válido e sob auditoria**.

> Projeto de estudo e portfólio. Os bancos, clientes e valores são fictícios, e a infraestrutura regulatória do Open Finance real (FAPI, mTLS, diretório) é simplificada.

![Java](https://img.shields.io/badge/Java-25-ea5b0c?style=flat-square&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1-4A2564?style=flat-square&logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-18-4A2564?style=flat-square&logo=postgresql&logoColor=white)
![Status](https://img.shields.io/badge/status-Fase%201%20em%20andamento-ea5b0c?style=flat-square)

## Arquitetura

```mermaid
flowchart LR
    A([Agente de IA]) -->|MCP| G[ai-gateway]
    G -.->|checa consentimento| AS[auth-server]
    G -->|REST| H[finance-hub]
    H -->|OAuth 2.1| O[(banco-orion)]
    H -->|OAuth 2.1| V[(banco-vega)]

    classDef roxo fill:#4A2564,stroke:#EA5B0C,stroke-width:2px,color:#fff
    classDef laranja fill:#EA5B0C,stroke:#4A2564,stroke-width:2px,color:#fff
    class A,O,V laranja
    class G,AS,H roxo
```

| Serviço | Papel | Status |
| --- | --- | --- |
| `banco-orion` | Banco fictício: contas, saldos e transações | Em construção |
| `banco-vega` | Segundo banco fictício | Planejado |
| `auth-server` | OAuth 2.1, login e consentimento | Em construção |
| `finance-hub` | Agrega os dados dos dois bancos | Planejado |
| `ai-gateway` | Governança dos agentes de IA: consentimento, limites e auditoria | Planejado |
| `finance-assistant` | Assistente financeiro com Spring AI | Planejado |

## Como rodar

**Pré-requisitos:** Java 25, Git e Docker. O Maven não precisa ser instalado: o projeto usa o Maven Wrapper (`mvnw`).

```bash
git clone https://github.com/vitoralemaorb/openfinance-lab.git
cd openfinance-lab

cp .env.example .env     # cria o arquivo de variáveis (defina as senhas e os segredos)
docker compose up -d     # sobe os PostgreSQL do banco-orion e do auth-server
docker compose ps        # aguarde os dois com o status "healthy"

./mvnw verify                                                # compila e roda os testes
java -jar banco-orion/target/banco-orion-0.1.0-SNAPSHOT.jar  # sobe o banco-orion (porta 8080)
java -jar auth-server/target/auth-server-0.1.0-SNAPSHOT.jar --spring.profiles.active=dev  # em outro terminal: sobe o auth-server (porta 9000)
```

O perfil `dev` cria a usuária de demonstração `ana`. No IntelliJ, informe `dev` no campo **Active profiles** da configuração de execução `AuthServerApplication`.

Cada serviço tem o seu próprio PostgreSQL: o do banco-orion na porta 5432 e o do auth-server na 5433. Se um banco cair, o outro continua no ar.

O banco-orion precisa do auth-server no ar para atender a API: a cada chamada, ele pergunta se o token ainda vale. Para isso, os dois leem o mesmo `BANCO_ORION_CLIENT_SECRET` do `.env`.

Com os serviços no ar:

- `http://localhost:8080/swagger-ui.html`: documentação da API do banco-orion, com testes pelo navegador. As chamadas exigem um access token do auth-server: clique em **Authorize** e cole o token.
- `http://localhost:8080/actuator/health`: deve responder `{"status":"UP"}`
- `http://localhost:9000/.well-known/openid-configuration`: endpoints anunciados pelo auth-server
- `http://localhost:9000/login`: login da usuária fictícia `ana`, com a senha definida no `.env`

Na primeira subida, o Flyway cria as tabelas de cada serviço. No banco-orion, ele insere os dados fictícios (3 clientes, 5 contas e 186 transações). No auth-server, só no perfil `dev`, a usuária `ana` é criada no banco, com a senha do `.env` guardada em hash BCrypt.

Os testes usam o Testcontainers: cada execução sobe um PostgreSQL próprio, num container descartável. Basta o Docker estar rodando; o `docker compose up` não é necessário para o `verify`.

Para desligar os bancos: `docker compose down` (os dados ficam guardados nos volumes). Para apagar também os dados dos dois bancos: `docker compose down -v`.

No Windows, sem Git Bash, use `mvnw.cmd verify`.

### Como obter um access token

No Windows, com o auth-server no ar, o script cria um consentimento, faz o fluxo authorization code + PKCE e copia o token para a área de transferência:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\obter-token.ps1
```

1. O navegador abre: entre como `ana`, confira os dados do pedido e clique em **Autorizar**. Em **Recusar**, a receptora recebe `access_denied`, e nenhum token é emitido.
2. No final, ele mostra um erro de conexão. É esperado: o `finance-hub` (porta 8090) ainda não existe.
3. Copie a URL da barra de endereço, cole no terminal e use o token no **Authorize** do Swagger.

Opções: `-Scope "openid accounts transactions"` troca os escopos e as permissões do consentimento (padrão: `openid accounts balances`; o `accounts` é obrigatório), e `-ShowClaims` mostra os dados do token, incluindo o CPF e o `consent_id`.

## API do banco-orion

Inspirada nas APIs de Contas do Open Finance Brasil. Todos os erros seguem o formato ProblemDetail (RFC 9457).

| Método e rota | O que retorna |
| --- | --- |
| `GET /open-banking/accounts/v1/accounts` | Contas do cliente |
| `GET /open-banking/accounts/v1/accounts/{accountId}` | Dados cadastrais de uma conta |
| `GET /open-banking/accounts/v1/accounts/{accountId}/balances` | Saldo disponível |
| `GET /open-banking/accounts/v1/accounts/{accountId}/transactions?fromDate=&toDate=` | Extrato paginado por período |

Todas as rotas exigem um access token emitido pelo auth-server, com o escopo da rota (`accounts`, `balances` ou `transactions`). A cliente é identificada pelo CPF que vem no token: cada uma só enxerga as próprias contas, e a conta de outra pessoa responde 404, como se não existisse.

O banco confere o token por introspecção (`/oauth2/introspect`) a cada chamada. Por isso, a revogação do consentimento vale na hora, mesmo com o token ainda no prazo:

| Status | Quando |
| --- | --- |
| `401` | Sem token, ou token vencido, inválido ou de um consentimento que não vale mais |
| `403` | Token sem o escopo da rota, sem o consentimento (`consent_id`) ou sem o CPF |
| `503` | O banco não conseguiu conferir o token no auth-server; o motivo fica no log do banco |

Para ver a revogação funcionando, siga o [teste manual da spec](docs/specs/consentimento.md#72-passo-a-passo-powershell).

## Modelo de dados

### banco-orion

```mermaid
erDiagram
    customer ||--o{ account : "possui"
    account ||--o{ account_transaction : "registra"

    customer {
        uuid id PK
        varchar cpf UK
        varchar name
        varchar email
        timestamptz created_at
    }
    account {
        uuid id PK
        uuid customer_id FK
        varchar branch
        varchar number
        varchar type "CHECKING ou SAVINGS"
        numeric balance "nunca negativo"
        varchar currency
        timestamptz created_at
    }
    account_transaction {
        uuid id PK
        uuid account_id FK
        varchar type "CREDIT ou DEBIT"
        numeric amount "sempre positivo"
        varchar category
        varchar description
        timestamptz booked_at
    }
```

Um cliente tem várias contas, e uma conta tem várias transações. O valor da transação é sempre positivo: quem diz se o dinheiro entrou ou saiu é o `type`. As tabelas são criadas pelas migrações do Flyway, em `banco-orion/src/main/resources/db/migration`.

### auth-server

```mermaid
erDiagram
    app_user {
        uuid id PK
        varchar username UK
        varchar password_hash "hash BCrypt, nunca a senha"
        varchar cpf UK "11 dígitos, a ponte com os bancos"
        boolean enabled "false bloqueia o login"
        timestamptz created_at
    }
```

A senha nunca é guardada: só o hash BCrypt, com o prefixo `{bcrypt}`. No login, o Spring Security calcula o hash da senha digitada e compara com o guardado. Um usuário com `enabled` falso continua no banco, mas não consegue entrar. O `cpf` identifica a pessoa nos bancos: o auth-server o coloca no access token, e é por ele que o banco acha a cliente.

## Estrutura

```
openfinance-lab/
├── pom.xml              ← POM pai: Spring Boot, Java e versão do projeto
├── mvnw, .mvn/          ← Maven Wrapper
├── docker-compose.yaml  ← infraestrutura local (um PostgreSQL por serviço)
├── .env.example         ← modelo das variáveis de ambiente
├── banco-orion/         ← primeiro banco fictício
├── auth-server/         ← servidor de autorização OAuth 2.1
├── scripts/             ← scripts de apoio ao desenvolvimento
├── docs/                ← documentação do projeto
│   ├── adr/             ← registros das decisões de arquitetura
│   └── specs/           ← especificações das funcionalidades
└── .github/             ← template de Pull Request
```

Cada serviço é um módulo Maven que herda do `pom.xml` da raiz, que por sua vez herda do `spring-boot-starter-parent`. As credenciais ficam no `.env`, que nunca vai para o Git.

## Roadmap

- [x] **Fase 0 · Fundações**: monorepo Maven, Docker Compose, PostgreSQL, Flyway e fluxo de PRs
- [ ] **Fase 1 · Bancos e consentimento**: APIs bancárias e OAuth 2.1 com consentimento *(em andamento)*
- [ ] **Fase 2 · Sistema distribuído**: agregador, eventos com Kafka, observabilidade e CI
- [ ] **Fase 3 · IA governada**: assistente com Spring AI e MCP, limites e auditoria
- [ ] **Fase 4 · Cloud**: deploy e demo pública

## Documentação

- [`docs/VERSIONAMENTO.md`](docs/VERSIONAMENTO.md): fluxo de trabalho (branches, commits e Pull Requests), versionamento, convenções do banco e regra de idioma
- Especificações:
  - [Consentimento (Fase 1, Etapa D)](docs/specs/consentimento.md)
- Decisões de arquitetura:
  - [ADR-0001: Monorepo com Maven multi-módulo](docs/adr/0001-monorepo-maven-multi-modulo.md)
  - [ADR-0002: O Flyway cria as tabelas; o Hibernate só valida](docs/adr/0002-flyway-cria-as-tabelas.md)
  - [ADR-0003: Valores monetários como número no JSON](docs/adr/0003-valores-monetarios-no-json.md)
  - [ADR-0004: Consentimento no auth-server, conferido pelo banco por introspecção](docs/adr/0004-consentimento-no-auth-server.md)

## Autor

**Vítor Hugo** · [LinkedIn](https://www.linkedin.com/in/vitoralemao) · [GitHub](https://github.com/vitoralemaorb)
