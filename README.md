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

Para ver a revogação funcionando, siga o [teste do consentimento](#como-testar).

## Consentimento

O consentimento é a autorização que a cliente dá para um aplicativo ler os dados dela no banco. Ele registra **quem** pediu, **quais dados** pode ler e **até quando**. Sem um consentimento válido, o banco não entrega nada.

No exemplo, a cliente é a Ana, e o aplicativo que pede os dados (a *receptora*) é o `finance-hub`. Enquanto ele não existe, o script `obter-token.ps1` faz o papel dele.

```mermaid
%%{init: {"themeVariables": {"actorBkg": "#4A2564", "actorBorder": "#EA5B0C", "actorTextColor": "#fff"}}}%%
sequenceDiagram
    actor Ana
    participant H as finance-hub
    participant AS as auth-server
    participant O as banco-orion

    Ana->>H: quer ver as contas no app
    H->>AS: cria o consentimento (dados e prazo)
    AS-->>H: consentId, aguardando autorização
    H->>Ana: manda para o auth-server
    Ana->>AS: entra, confere o pedido e autoriza
    AS-->>H: code, trocado pelo access token
    H->>O: pede as contas com o token
    O->>AS: este token ainda vale?
    AS-->>O: sim, o consentimento está autorizado
    O-->>H: contas da Ana
```

O consentimento passa por até três estados:

| Estado | Significado |
| --- | --- |
| `AWAITING_AUTHORISATION` | Criado, à espera da decisão da cliente, por até 60 minutos |
| `AUTHORISED` | Autorizado: o banco responde até a data de expiração |
| `REJECTED` | Recusado, revogado ou vencido. É o estado final: para voltar a ler os dados, é preciso criar outro |

### O que acontece na revogação

A receptora revoga o consentimento pela API do auth-server (`DELETE /open-banking/consents/v1/consents/{consentId}`), e ele passa a `REJECTED`. Na chamada seguinte, o banco pergunta pelo token, o auth-server responde que não vale mais, e o banco devolve `401`, mesmo com o token ainda no prazo. Ainda não há uma tela para a própria cliente revogar.

### Como testar

1. Rode o `scripts/obter-token.ps1` ([como usar](#como-obter-um-access-token)) e guarde o `consentId` que ele mostra.
2. No Swagger do banco-orion, consulte as contas com o token: `200`.
3. Revogue o consentimento com os passos 1 e 7 do [teste manual da spec](docs/specs/consentimento.md#72-passo-a-passo-powershell), usando em `$consentId` o valor guardado.
4. Repita a consulta, com o mesmo token: `401`.

Faça tudo em até 5 minutos, o prazo do access token: depois disso, o `401` viria do vencimento, e não da revogação. O teste manual da spec mostra também cada etapa à mão, sem o script, e o histórico de estados no banco de dados.

### O que é diferente do Open Finance real

No Open Finance Brasil, cada banco tem o próprio servidor de autorização e guarda os consentimentos dos seus clientes. Aqui, **um único auth-server central** faz esse papel para todos os bancos. É a maior simplificação do projeto: evita repetir o mesmo servidor em cada banco. Os motivos estão no [ADR-0004](docs/adr/0004-consentimento-no-auth-server.md).

Outro limite desta fase: os tokens ficam na memória do auth-server. Se ele reiniciar, os tokens deixam de valer, mas os consentimentos continuam no banco de dados como `AUTHORISED`. Nesse caso, revogue o antigo e crie um novo.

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
    consent ||--|{ consent_permission : "permite"
    consent ||--|{ consent_status_history : "registra"

    app_user {
        uuid id PK
        varchar username UK
        varchar password_hash "hash BCrypt, nunca a senha"
        varchar cpf UK "11 dígitos, a ponte com os bancos"
        boolean enabled "false bloqueia o login"
        timestamptz created_at
    }
    consent {
        uuid id PK
        varchar client_id "a receptora que pediu"
        varchar cpf "a cliente, sem FK para app_user"
        varchar status "AWAITING_AUTHORISATION, AUTHORISED ou REJECTED"
        timestamptz expiration_date_time
        varchar rejected_by "só no REJECTED"
        varchar rejection_reason "só no REJECTED"
        timestamptz status_updated_at
        timestamptz created_at
        bigint version "trava otimista"
    }
    consent_permission {
        uuid consent_id PK, FK
        varchar permission PK "ex.: ACCOUNTS_READ"
    }
    consent_status_history {
        uuid id PK
        uuid consent_id FK
        varchar from_status "vazio na criação"
        varchar to_status
        varchar changed_by "USER, ASPSP ou TPP"
        varchar rejection_reason "só na ida para REJECTED"
        timestamptz changed_at
    }
```

A senha nunca é guardada: só o hash BCrypt, com o prefixo `{bcrypt}`. No login, o Spring Security calcula o hash da senha digitada e compara com o guardado. Um usuário com `enabled` falso continua no banco, mas não consegue entrar. O `cpf` identifica a pessoa nos bancos: o auth-server o coloca no access token, e é por ele que o banco acha a cliente.

O `consent` guarda o estado atual do consentimento; o `consent_permission`, os dados que ele libera; e o `consent_status_history`, cada mudança de estado, com quem a fez (`USER` é a cliente, `ASPSP` é a instituição e `TPP` é a receptora) e quando. O histórico só recebe inclusões: nada é alterado nem apagado. O `cpf` do consentimento não tem chave estrangeira para `app_user` de propósito: recusar um CPF sem cadastro revelaria à receptora quem é cliente.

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
  - [x] Etapa A: API do banco-orion
  - [x] Etapa B: auth-server
  - [x] Etapa C: o banco exige token e escopos, e cada cliente só vê as próprias contas
  - [x] Etapa D: consentimento, com revogação imediata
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
