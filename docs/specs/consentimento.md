# Spec: consentimento (Fase 1, Etapa D)

- **Status:** Aceita; implementação em andamento (seção 4)
- **Data:** 2026-12-22
- **Módulos afetados:** `auth-server` (a maior parte), `banco-orion` e `scripts/`

A implementação segue os PRs da seção 4, e cada um segue o fluxo de uma
tarefa de `docs/VERSIONAMENTO.md` (seção 1).

---

## 1. Contexto e objetivo

### O problema

Hoje, um access token emitido pelo `auth-server` vale até expirar, para
qualquer conta da cliente, e ninguém consegue desfazer a autorização. A tela
de "consentimento" é a tela padrão do Spring Authorization Server: ela só
aprova escopos (`accounts`, `balances`, `transactions`) e não guarda nenhum
registro de negócio. Faltam três coisas que definem o Open Finance:

1. **Um registro do consentimento:** o que foi pedido, por quem, para qual
   cliente e até quando, com um estado auditável.
2. **O vínculo entre o token e o consentimento:** o token precisa dizer de
   qual consentimento ele nasceu.
3. **A revogação com efeito imediato:** revogado o consentimento, o banco
   para de responder já na próxima chamada, mesmo com o token ainda dentro
   do prazo.

### O objetivo

Ao final da Etapa D, a receptora (o `finance-hub`, simulado pelo script)
consegue:

1. criar um consentimento por API, informando o CPF da cliente, as
   permissões e a data de expiração;
2. mandar a cliente ao `auth-server`, onde ela entra, vê numa tela própria o
   que está sendo pedido e autoriza ou recusa;
3. receber um access token com o claim `consent_id`;
4. ler os dados no `banco-orion`, que confere a cada chamada se o
   consentimento continua `AUTHORISED`;
5. revogar o consentimento por API e ver o banco responder `401` na chamada
   seguinte.

### Fora do escopo (Fase 1)

| Fica de fora | Por quê | Quando volta |
| --- | --- | --- |
| FAPI, mTLS, PAR, JARM, request object assinado e DCR | Infraestrutura regulatória, já declarada como simplificada no README | Não planejado |
| Diretório de participantes | Há só uma receptora e um auth-server | Não planejado |
| Escolha das contas pela cliente | O `auth-server` não conhece as contas: elas estão no banco | Pontos em aberto (8.2) |
| Consentimento de pagamento (e o estado `CONSUMED`) | A Fase 1 é só leitura de dados | Não planejado |
| Tela para a cliente listar e revogar consentimentos | Decisão desta spec: a revogação é só por API | Fase 2, se fizer sentido |
| Consentimento sem data de expiração | Simplifica as regras de expiração | Pontos em aberto |
| `banco-vega` e consentimento por banco | O `banco-vega` ainda não existe | Pontos em aberto (8.1) |
| Persistir as autorizações do SAS no PostgreSQL | Hoje ficam em memória e se perdem ao reiniciar | Fase 2 |
| Cache da introspecção nos bancos | Primeiro fazer funcionar, depois otimizar | Fase 2 |
| Renovação do consentimento | Não existe na Fase 1 | Não planejado |
| Expor o histórico de estados pela API | O OFB não expõe; na Fase 1, a consulta é direto no banco de dados | Fase 3, para a auditoria do `ai-gateway` |
| Finalidade do consentimento | Não existe na API do OFB: a receptora mostra no aplicativo dela | Pontos em aberto (8.8) |

---

## 2. Decisões técnicas e arquiteturais

### 2.1 O plano atual comparado com o Open Finance Brasil

No Open Finance Brasil, o fluxo de dados é:

1. A receptora pega um token `client_credentials` com o escopo `consents` no
   servidor de autorização da **transmissora** (o banco).
2. Ela cria o consentimento: `POST /open-banking/consents/v3/consents`, com
   o CPF da cliente (`loggedUser`), as `permissions` e a
   `expirationDateTime`. A resposta traz o `consentId` (uma URN) e o status
   `AWAITING_AUTHORISATION`.
3. Ela redireciona a cliente ao `/authorize` da transmissora com o escopo
   dinâmico `consent:{consentId}` (no OFB real, dentro de um request object
   enviado por PAR).
4. A cliente entra na transmissora, vê o consentimento, escolhe as contas e
   autoriza: o status vira `AUTHORISED`. Se recusar, `REJECTED`.
5. A receptora troca o code pelo token, que carrega o escopo
   `consent:{consentId}`.
6. A cada chamada de dados, a transmissora confere se o consentimento ainda
   está `AUTHORISED` e se as permissões cobrem a rota.
7. A revogação (`DELETE /consents/{consentId}`) leva o status a `REJECTED`,
   com o motivo no objeto `rejection`.

Diferenças importantes para o plano atual:

| Ponto do plano | No Open Finance Brasil | O que fazer aqui |
| --- | --- | --- |
| Entidade `Consent` no `auth-server` | O consentimento fica na transmissora, que também é o servidor de autorização | **Adotar**, mas o `auth-server` é central e atende os dois bancos. É a maior simplificação: ver 2.2 |
| Consentimento criado na tela, durante o `/authorize` | Criado **antes**, por API da receptora | **Adotar o modelo do OFB**: `POST /consents` antes do redirecionamento |
| Estados `AWAITING_AUTHORISATION`, `AUTHORISED`, `REJECTED`, `CONSUMED` | No consentimento de **dados** são só os três primeiros. `CONSUMED` é do consentimento de **pagamento**, que é de uso único | **Adotar os três** e **tirar o `CONSUMED`** |
| Revogação como um estado próprio | Não há estado `REVOKED`: revogar é ir para `REJECTED` com o motivo | **Adotar**: `REJECTED` com `rejectedBy` e `rejectionReason` |
| Claim `consent_id` no token | O token carrega o escopo `consent:{consentId}` | **Adotar os dois**: o escopo, como no OFB, e o claim `consent_id`, derivado dele, para o banco não precisar interpretar escopo |
| Banco confere por introspecção | A transmissora consulta o próprio banco de dados | **Adotar a introspecção**: aqui o servidor de autorização é outro processo |
| Tela de consentimento customizada | A transmissora mostra as permissões e as contas | **Adotar**, sem a escolha das contas |
| Permissões x escopos | O consentimento tem `permissions` (`ACCOUNTS_READ`...), e o token tem escopos | **Adotar as permissões**, com um mapeamento fixo permissão → escopo (2.6) |
| `consentId` como URN | `urn:<instituição>:<id>` | **Adotar**: `urn:openfinance-lab:<uuid>` |
| Versão `v3` na URL | `/open-banking/consents/v3/consents` | **Simplificar**: `v1`, como as contas, que também começaram em `v1` (`docs/VERSIONAMENTO.md`) |
| Envelope `data`, `links` e `meta` | Toda resposta tem os três | **Adotar só o `data`**: `links` e `meta` ficam de fora |
| Expiração do `AWAITING_AUTHORISATION` | 60 minutos sem autorização: `REJECTED` com `CONSENT_EXPIRED` | **Adotar**, calculada na leitura, sem agendador (2.8) |
| `expirationDateTime` opcional (consentimento por prazo indeterminado) | Permitido, até 12 meses ou indeterminado, conforme a versão | **Simplificar**: obrigatória, no futuro e até 12 meses. O limite de 12 meses **na criação** é regra nossa: no oficial, ele aparece na renovação (8.5) |

### 2.2 Onde mora o consentimento

| Opção | Prós | Contras |
| --- | --- | --- |
| **A. No `auth-server` central** | Já é o plano; o servidor de autorização já está pronto; um só lugar para criar, autorizar e revogar | Não é fiel ao OFB, em que cada banco tem o seu servidor de autorização |
| B. Em cada banco, com um servidor de autorização por banco | Fiel ao OFB | Duplica o `auth-server`; a Fase 1 ficaria várias vezes maior |
| C. No banco, com o `auth-server` consultando o banco | Fica perto dos dados | Inverte a dependência e espalha o fluxo por dois serviços |

**Decisão: A.** O `auth-server` faz o papel da "parte de consentimento" de
todas as transmissoras. O README já declara que a infraestrutura regulatória
é simplificada; esta spec acrescenta o ponto ao README. A consequência para o
`banco-vega` está em 8.1.

### 2.3 Como a receptora cria o consentimento

| Opção | Prós | Contras |
| --- | --- | --- |
| **A. API `POST /consents`, autenticada por token `client_credentials` com o escopo `consents`** | É o OFB; mostra o segundo grant do OAuth; o consentimento existe antes da cliente | O `auth-server` passa a ser também resource server dessa rota |
| B. API autenticada direto por `client_secret_basic` | Um passo a menos | Foge do OFB e do padrão "toda API exige token" |
| C. Criado na tela de consentimento | Nenhuma API nova | A receptora não sabe o `consentId` antes, não há `AWAITING_AUTHORISATION` real, e foge do OFB |

**Decisão: A.** O client `finance-hub` ganha o grant `client_credentials` e
o escopo `consents`.

**A API só aceita o token da própria receptora.** O escopo é cadastrado no
client, e não em cada grant: até o PR 7, a Ana também conseguia um token com
`consents` pelo `authorization_code`. O validador (2.4) fecha esse caminho, e a
regra abaixo continua valendo por si, sem depender dele. Como o `clientId`
vem do `sub` (3.4), esse token criaria um consentimento com `client_id = ana`.
Por isso a cadeia 2 (2.10) exige também que o `sub` esteja no `aud`:

| Token | `sub` | `aud` | Resposta |
| --- | --- | --- | --- |
| Da receptora (`client_credentials`) | `finance-hub` | `finance-hub` | segue |
| De uma usuária (`authorization_code`) | `ana` | `finance-hub` | `403` |

O critério não é a presença do `cpf` porque ele falharia aberto: se o claim
deixasse de ir no token, a API aceitaria a usuária. Com `sub` e `aud`, a falta
de um dos dois recusa. A regra fica na cadeia, e não no controller, para valer
em toda rota da API.

### 2.4 Como o `/oauth2/authorize` sabe de qual consentimento se trata

| Opção | Prós | Contras |
| --- | --- | --- |
| **A. Escopo dinâmico `consent:{consentId}`** | É o OFB; o escopo vai para o token e sobrevive ao refresh | O SAS só aceita escopos cadastrados: precisa de um validador próprio |
| B. Parâmetro extra `consent_id` na URL | Mais simples de ler | Não chega ao token sozinho: teria que ser guardado nos atributos da autorização; foge do OFB |

**Decisão: A.** Um validador de escopo próprio, encaixado no
`OAuth2AuthorizationCodeRequestAuthenticationProvider` (no lugar do
validador padrão de escopo, mantendo o de `redirect_uri`), aceita
exatamente um `consent:{consentId}` e confere o consentimento:

- existe e foi criado pelo mesmo `client_id` que está pedindo;
- está `AWAITING_AUTHORISATION` e não expirou;
- os escopos de dados pedidos são **exatamente** os que as permissões do
  consentimento dão (2.6). O `openid` continua opcional.

Os escopos sem `consent:` também precisam estar no cadastro do client, como no
validador padrão.

Qualquer falha responde `invalid_scope`, redirecionando para o
`redirect_uri`, como o SAS já faz. Um pedido de escopos de dados **sem**
`consent:` também é recusado, e até um só com `openid`: todo pedido de
autorização precisa de um consentimento.

> O validador roda duas vezes: antes do login, quando a cliente ainda é
> anônima, e de novo depois dele, quando o SAS repete o pedido guardado. Na
> primeira passada não há CPF para comparar. Na segunda, haveria, mas ainda
> não é a hora em que o estado muda. Por isso a conferência do CPF que vale
> fica na decisão, e a tela faz uma conferência só para mostrar o erro
> (2.5).

### 2.5 Tela de consentimento e mudança de estado

O SAS permite trocar a tela (`authorizationEndpoint.consentPage(...)`), mas
a tela é só a interface: o formulário dela faz `POST /oauth2/authorize`, e
quem decide é o SAS. Por isso há duas peças:

1. **`ConsentPageController` (GET `/oauth2/consent`), com Thymeleaf:**
   carrega o consentimento pelo escopo `consent:` recebido, confere o CPF da
   cliente logada e mostra o nome do client, as permissões em português, a
   data de expiração e o CPF mascarado. Botões **Autorizar** e **Recusar**.
   Sem caixas de seleção: no OFB, a cliente aceita ou recusa o consentimento
   inteiro.
2. **`ConsentDecisionCustomizer`**, encaixado no
   `OAuth2AuthorizationConsentAuthenticationProvider`
   (`setAuthorizationConsentCustomizer`): roda no `POST`, do lado do
   servidor. Confere de novo o consentimento (estado, expiração e CPF da
   cliente logada) e grava a decisão:
   - autorizou: `AUTHORISED`;
   - recusou: `REJECTED`, `rejectedBy = USER`, `CUSTOMER_MANUALLY_REJECTED`;
   - CPF diferente do consentimento: `REJECTED`, `rejectedBy = ASPSP`,
     `INTERNAL_SECURITY_REASON`, e o pedido falha com `access_denied`.

A conferência no `POST` é a que vale: alguém pode montar o `POST` sem passar
pela tela. A da tela é para a cliente ver um erro claro.

**Como o customizador reconhece a recusa:** ele olha só os escopos que vieram
no clique, e nunca a soma que o SAS faz com os já aprovados (seção 8). É tudo ou
nada: se faltar algum escopo do pedido (o `openid` não conta), é recusa. Quando a
decisão não é aceita, ele apaga os escopos, e o próprio SAS responde
`access_denied`. Isso vale também para um consentimento já decidido ou mudado ao
mesmo tempo, que fica como está, e para um vencido, que fica gravado como
`REJECTED` com `CONSENT_EXPIRED`.

**Thymeleaf** (`spring-boot-starter-thymeleaf`) é dependência nova: só entra
depois da página no Notion.

Como cada consentimento tem um escopo `consent:` novo, o SAS sempre mostra
a tela (ele só a pula quando todos os escopos já foram aprovados antes).

### 2.6 Permissões e escopos

Permissões da Fase 1, um subconjunto das do OFB:

| Permissão (`ConsentPermission`) | Escopo no token | Rotas do banco |
| --- | --- | --- |
| `ACCOUNTS_READ` | `accounts` | `GET /accounts` e `GET /accounts/{id}` |
| `ACCOUNTS_BALANCES_READ` | `balances` | `GET /accounts/{id}/balances` |
| `ACCOUNTS_TRANSACTIONS_READ` | `transactions` | `GET /accounts/{id}/transactions` |

- **Regra de agrupamento:** `ACCOUNTS_BALANCES_READ` e
  `ACCOUNTS_TRANSACTIONS_READ` exigem `ACCOUNTS_READ` (sem listar as contas,
  não há `accountId` para consultar). Sem ela, `422`.
- **Simplificação:** o OFB exige também `RESOURCES_READ` em todo grupo. Aqui
  fica de fora porque não há API de recursos.
- **Quem garante o quê:** o validador (2.4) só deixa sair token com os
  escopos que as permissões dão. Assim o banco continua checando só o
  escopo (`SecurityConfig` sem mudança nas regras) e, por introspecção, se o
  consentimento vale.

### 2.7 Como o banco confere se o consentimento ainda vale

| Opção | Prós | Contras |
| --- | --- | --- |
| A. Manter o JWT validado localmente e não conferir mais nada | Sem chamada de rede | Revogação não tem efeito até o token expirar |
| **B. Introspecção (`/oauth2/introspect`) no lugar da validação local do JWT** | Revogação com efeito imediato; é o suporte padrão do Spring Security (`opaqueToken`); sem dependência nova | Uma chamada ao `auth-server` por requisição; se ele cair, o banco recusa tudo |
| C. JWT local mais um `GET /consents/{id}` a cada chamada | Separa as duas checagens | Duas peças de segurança para manter; a rota de consulta é da receptora, não do banco |
| D. Token de vida curtíssima (1 minuto) | Simples | A revogação ainda demora; muitos refresh |

**Decisão: B**, que já era o plano da Fase 1.

- **No `auth-server`:** um `ConsentAwareIntrospectionProvider` decora o
  `OAuth2TokenIntrospectionAuthenticationProvider`. Se o provider padrão diz
  `active: true` e o token tem `consent_id`, ele carrega o consentimento; se
  não estiver `AUTHORISED` ou tiver expirado, a resposta vira
  `{"active": false}`. A resposta ativa já traz todos os claims do token,
  inclusive `cpf` e `consent_id`. Se o consentimento mudar durante a consulta
  (`@Version`), a resposta também é `{"active": false}`: de `AUTHORISED`, ele
  só vai para `REJECTED`. O decorador não é um bean, para o Spring Security não
  o usar também no login.
- **No `banco-orion`:** `oauth2ResourceServer(o -> o.opaqueToken(...))` no
  lugar do `jwt(...)`, com um client próprio, `banco-orion`
  (`client_credentials`, `client_secret_basic`), para se autenticar na
  introspecção. O principal passa a ser um `OAuth2AuthenticatedPrincipal`, e
  não um `Jwt`. As autoridades `SCOPE_*` continuam iguais.
- **Se a introspecção falha:** o banco responde `503` em `ProblemDetail`, sem
  dados, e registra o erro no log. Vale para o `auth-server` fora do ar,
  travado ou recusando o segredo do banco. O `401` fica só para o token
  inativo: é o que diz à receptora que o problema é o token. O banco espera no
  máximo 2 segundos para conectar e 3 pela resposta. O padrão do Spring
  Security não tem limite, e um `auth-server` travado prenderia também o banco.
- **O banco exige `consent_id`:** token ativo sem `consent_id` responde
  `403`, como já acontece sem `cpf`. Isso barra, por exemplo, o token de
  `client_credentials` da receptora.
- **Muda os testes do `banco-orion`:** `jwt()` vira `opaqueToken()`.

### 2.8 Expiração sem agendador

| Opção | Prós | Contras |
| --- | --- | --- |
| **A. Calcular na leitura:** quem carrega o consentimento confere o relógio e grava a transição | Sem agendador; o estado lido está sempre certo | Um consentimento que ninguém lê fica com o status antigo no banco |
| B. `@Scheduled` varrendo a tabela | O banco fica sempre atualizado | Mais uma peça, com teste difícil, e uma janela entre as varreduras |

**Decisão: A.** O `Consent` tem um método
`expireIfNeeded(Instant now)`, e o `ConsentService` o chama sempre que
carrega um consentimento. As regras:

- `AWAITING_AUTHORISATION` criado há mais de 60 minutos: `REJECTED`,
  `rejectedBy = ASPSP`, `CONSENT_EXPIRED`;
- `AWAITING_AUTHORISATION` com `expirationDateTime` no passado, mesmo antes
  dos 60 minutos: também `REJECTED`, `ASPSP`, `CONSENT_EXPIRED`. Vale o prazo
  que vencer primeiro, e o motivo é o mesmo porque a cliente nunca
  autorizou. É decisão nossa;
- `AUTHORISED` com `expirationDateTime` no passado: `REJECTED`,
  `rejectedBy = ASPSP`, `CONSENT_MAX_DATE_REACHED`;
- `REJECTED`: não muda nada e não dá erro, porque ler um consentimento
  rejeitado precisa funcionar.

No instante exato do prazo, o consentimento ainda vale: só expira depois
dele. O `authorise`, o `reject` e o `revoke` também conferem os prazos, para
não depender de quem chama. Por isso, o `DELETE` de um consentimento vencido
responde `422`. A expiração descoberta ali fica gravada mesmo com o erro.

A entidade recebe a hora por parâmetro. Quem a fornece é o `ConsentService`,
com um bean `Clock` (UTC), criado no PR 5 e trocado nos testes por um
`Clock.fixed(...)`.

### 2.9 Máquina de estados

```mermaid
stateDiagram-v2
    [*] --> AWAITING_AUTHORISATION: POST /consents
    AWAITING_AUTHORISATION --> AUTHORISED: cliente autoriza
    AWAITING_AUTHORISATION --> REJECTED: cliente recusa, CPF diferente, 60 min, expirationDateTime, DELETE
    AUTHORISED --> REJECTED: DELETE ou expirationDateTime
    REJECTED --> [*]
```

| De | Evento | Para | `rejectedBy` | `rejectionReason` |
| --- | --- | --- | --- | --- |
| `AWAITING_AUTHORISATION` | cliente autoriza | `AUTHORISED` | | |
| `AWAITING_AUTHORISATION` | cliente recusa | `REJECTED` | `USER` | `CUSTOMER_MANUALLY_REJECTED` |
| `AWAITING_AUTHORISATION` | CPF da cliente logada diferente | `REJECTED` | `ASPSP` | `INTERNAL_SECURITY_REASON` |
| `AWAITING_AUTHORISATION` | 60 minutos sem decisão | `REJECTED` | `ASPSP` | `CONSENT_EXPIRED` |
| `AWAITING_AUTHORISATION` | passou da `expirationDateTime` antes da decisão | `REJECTED` | `ASPSP` | `CONSENT_EXPIRED` |
| `AWAITING_AUTHORISATION` | `DELETE` da receptora | `REJECTED` | `USER` | `CUSTOMER_MANUALLY_REJECTED` |
| `AUTHORISED` | `DELETE` da receptora | `REJECTED` | `USER` | `CUSTOMER_MANUALLY_REVOKED` |
| `AUTHORISED` | passou da `expirationDateTime` | `REJECTED` | `ASPSP` | `CONSENT_MAX_DATE_REACHED` |
| `REJECTED` | autorizar, recusar ou revogar | erro `422` | | |

As transições ficam **dentro da entidade** (`authorise()`, `reject(...)`,
`revoke()`, `expireIfNeeded(...)`), que lança
`InvalidConsentStatusException` se o estado atual não permitir. Assim a
regra fica num lugar só e é testada sem Spring. Cada linha da tabela, mais a
criação, também acrescenta uma linha no histórico (2.13).

> O oficial não escreve o `rejectedBy` nem o motivo do `DELETE`. Usar `USER`
> com `CUSTOMER_MANUALLY_REVOKED` (ou `CUSTOMER_MANUALLY_REJECTED`, se ainda
> aguardava) é decisão nossa, deduzida da regra "cliente solicitou a
> revogação na receptora" (8.5).

### 2.10 Configuração de segurança do `auth-server`

Hoje o `auth-server` não declara nenhuma `SecurityFilterChain`: tudo vem da
autoconfiguração do Spring Boot. A tela, o validador e a introspecção exigem
configurar o SAS, e aí a autoconfiguração deixa de valer. Ficam três
cadeias, na ordem:

1. **`@Order(1)` servidor de autorização:**
   `http.oauth2AuthorizationServer(...)` (no Spring Security 7, o SAS faz
   parte do próprio Spring Security), com OIDC, a tela de consentimento, o
   validador de escopo, o customizador da decisão e a introspecção
   decorada. Sem login, redireciona para `/login`.
2. **`@Order(2)` API de consentimentos:** `securityMatcher("/open-banking/**")`,
   `oauth2ResourceServer(jwt)` validando com as chaves do próprio
   `auth-server`, `SCOPE_consents`, só o token da própria receptora (2.3), sem
   sessão e sem CSRF.
3. **`@Order(3)` padrão:** `formLogin`, tudo autenticado.

Esse refatoramento entra **sozinho, num PR sem mudança de comportamento**
(PR 4), com teste provando que o login, o token e o issuer continuam iguais.

### 2.11 Dois customizadores de token

O SAS procura **um único** bean `OAuth2TokenCustomizer<JwtEncodingContext>`.
Com dois `@Component` (o `CpfClaimCustomizer` e o novo
`ConsentClaimCustomizer`), ele não sabe qual usar e ignora os dois, sem avisar:
a aplicação sobe, mas o token sai sem `cpf` e sem `consent_id`.

**Decisão:** os dois deixam de ser `@Component`, e uma classe
`TokenCustomizerConfig` registra um único bean que chama os dois, em ordem.
Os testes unitários do `CpfClaimCustomizer` continuam valendo.

### 2.12 Formato do erro

A API de consentimentos usa `ProblemDetail` (RFC 9457), como o banco.

| Situação | Status |
| --- | --- |
| JSON malformado ou campo obrigatório ausente | `400` |
| Sem token ou token inválido | `401` |
| Token sem o escopo `consents`, ou de uma usuária (2.3) | `403` |
| Consentimento não existe, é de outro client ou o id não é uma URN válida | `404` |
| Duas requisições mudaram o mesmo consentimento ao mesmo tempo (`@Version`); a segunda recebe o erro e pode tentar de novo | `409` |
| Regra de negócio: data no passado, mais de 12 meses, agrupamento de permissões, CPF inválido, revogar um `REJECTED` | `422` |

O consentimento de outro client responde `404`, e não `403`, pelo mesmo
motivo da conta de outra cliente: não revelar que ele existe (BOLA).

Os `422` levam o código oficial do Open Finance Brasil na propriedade `code`
do `ProblemDetail`:

| Situação | `code` |
| --- | --- |
| `DELETE` de um consentimento `REJECTED` | `CONSENTIMENTO_EM_STATUS_REJEITADO` |
| Agrupamento de permissões errado (2.6) | `COMBINACAO_PERMISSOES_INCORRETA` |
| Expiração no passado ou além de 12 meses | `DATA_EXPIRACAO_INVALIDA` |
| CPF inválido ou `rel` diferente de `CPF` | `ERRO_NAO_MAPEADO` |

Conferido em 2026-12-25 no swagger oficial de consentimento, v3.3.1. O
oficial não tem um código para o CPF: o `ERRO_NAO_MAPEADO` é o que ele manda
usar quando não há um código específico, e o `detail` explica o motivo.

### 2.13 Histórico dos estados

A tabela `consent` guarda só o estado atual. Quando um consentimento vira
`REJECTED`, perde-se quando ele foi `AUTHORISED`. Isso não basta para a
auditoria, e vai faltar na Fase 3, quando o `ai-gateway` precisar provar que
só leu dados com consentimento válido naquele momento.

| Opção | Prós | Contras |
| --- | --- | --- |
| A. Só o estado atual (como estava) | Simples | Sem auditoria: não dá para saber se o consentimento valia numa data passada |
| **B. Tabela `consent_status_history`, só de inclusão, gravada pela entidade** | Toda transição fica registrada, com quem fez e quando; a regra fica no domínio, junto das transições | Uma tabela e uma entidade a mais |
| C. Hibernate Envers (auditoria automática) | Nenhum código de histórico | Dependência nova; grava a linha inteira a cada mudança, e não o evento; esconde o que está acontecendo |
| D. Log da aplicação | Nenhuma tabela | Não dá para consultar nem garantir que ficou gravado |

**Decisão: B.**

- **Uma linha por transição**, inclusive a criação (`from_status` vazio,
  `to_status = AWAITING_AUTHORISATION`, `changed_by = TPP`).
- **Quem fez a mudança (`changed_by`):**

  | Transição | `changed_by` |
  | --- | --- |
  | Criação (`POST`) | `TPP` |
  | Autorização ou recusa na tela | `USER` |
  | `DELETE` da receptora | `USER`, a mesma regra do `rejectedBy` (2.9): a cliente revogou pelo aplicativo da receptora |
  | Expiração (60 minutos ou `expirationDateTime`) e CPF diferente | `ASPSP` |

  Em toda transição para `REJECTED`, o `changed_by` é igual ao
  `rejected_by` da `consent`.
- **Só inclusão:** nenhuma linha é alterada ou apagada. No Java,
  `ConsentStatusChange` não tem setters e só é criada pelo próprio `Consent`.
- **Não sai pela API na Fase 1:** o OFB não expõe o histórico, e o `GET`
  continua mostrando só o estado atual. Quem consulta, por enquanto, é quem
  tem acesso ao banco de dados (7.2, passo 9).
- **Não guarda dado pessoal:** só estados, motivos, atores e datas. O CPF
  continua só na `consent`.

---

## 3. Mapeamento de dados

### 3.1 Tabelas (auth-server)

Três migrações, uma mudança por migração. As próximas versões livres do
`auth-server` são `V3`, `V4` e `V5` (conferir branches abertas antes de criar).

**`V3__cria_tabela_consent.sql`**

```sql
-- V3: cria a tabela de consentimentos, criados pela receptora e autorizados pela cliente.
CREATE TABLE consent (
    id                     UUID         NOT NULL,
    client_id              VARCHAR(100) NOT NULL,
    cpf                    VARCHAR(11)  NOT NULL,
    status                 VARCHAR(30)  NOT NULL,
    expiration_date_time   TIMESTAMPTZ  NOT NULL,
    rejected_by            VARCHAR(10),
    rejection_reason       VARCHAR(40),
    status_updated_at      TIMESTAMPTZ  NOT NULL,
    created_at             TIMESTAMPTZ  NOT NULL,
    version                BIGINT       NOT NULL,

    CONSTRAINT pk_consent PRIMARY KEY (id),
    CONSTRAINT ck_consent_cpf_digits CHECK (cpf ~ '^[0-9]{11}$'),
    CONSTRAINT ck_consent_status CHECK (status IN ('AWAITING_AUTHORISATION', 'AUTHORISED', 'REJECTED')),
    CONSTRAINT ck_consent_rejected_by CHECK (rejected_by IN ('USER', 'ASPSP', 'TPP')),
    -- Só o REJECTED tem quem rejeitou e o motivo; os outros estados não têm nenhum dos dois.
    CONSTRAINT ck_consent_rejection CHECK (
        (status = 'REJECTED' AND rejected_by IS NOT NULL AND rejection_reason IS NOT NULL)
        OR (status <> 'REJECTED' AND rejected_by IS NULL AND rejection_reason IS NULL)
    )
);

-- A receptora consulta e revoga os próprios consentimentos.
CREATE INDEX idx_consent_client_id ON consent (client_id);
```

**`V4__cria_tabela_consent_permission.sql`**

```sql
-- V4: cria a tabela das permissões de cada consentimento.
CREATE TABLE consent_permission (
    consent_id UUID        NOT NULL,
    permission VARCHAR(50) NOT NULL,

    CONSTRAINT pk_consent_permission PRIMARY KEY (consent_id, permission),
    CONSTRAINT fk_consent_permission_consent FOREIGN KEY (consent_id) REFERENCES consent (id)
);
```

**`V5__cria_tabela_consent_status_history.sql`** (PR 3, ver 2.13)

```sql
-- V5: cria o histórico dos estados do consentimento. Só recebe inclusões: nada é alterado nem apagado.
CREATE TABLE consent_status_history (
    id               UUID        NOT NULL,
    consent_id       UUID        NOT NULL,
    from_status      VARCHAR(30),
    to_status        VARCHAR(30) NOT NULL,
    changed_by       VARCHAR(10) NOT NULL,
    rejection_reason VARCHAR(40),
    changed_at       TIMESTAMPTZ NOT NULL,

    CONSTRAINT pk_consent_status_history PRIMARY KEY (id),
    CONSTRAINT fk_consent_status_history_consent FOREIGN KEY (consent_id) REFERENCES consent (id),
    CONSTRAINT ck_consent_status_history_from_status CHECK (
        from_status IS NULL OR from_status IN ('AWAITING_AUTHORISATION', 'AUTHORISED', 'REJECTED')),
    CONSTRAINT ck_consent_status_history_to_status CHECK (
        to_status IN ('AWAITING_AUTHORISATION', 'AUTHORISED', 'REJECTED')),
    CONSTRAINT ck_consent_status_history_changed_by CHECK (changed_by IN ('USER', 'ASPSP', 'TPP')),
    -- Só a criação não tem estado anterior, e nada volta para AWAITING_AUTHORISATION.
    CONSTRAINT ck_consent_status_history_creation CHECK (
        (from_status IS NULL) = (to_status = 'AWAITING_AUTHORISATION')),
    -- Mesma regra da consent: só a ida para REJECTED tem motivo.
    CONSTRAINT ck_consent_status_history_rejection CHECK (
        (to_status = 'REJECTED') = (rejection_reason IS NOT NULL))
);

-- O histórico é sempre lido por consentimento.
CREATE INDEX idx_consent_status_history_consent_id ON consent_status_history (consent_id);
```

Escolhas:

- **`cpf` sem chave estrangeira para `app_user`:** a receptora informa o
  CPF antes do login. Recusar na criação um CPF que não existe revelaria
  quem é cliente; a conferência fica para a hora da autorização.
- **`client_id` como texto:** os clients ficam no `application.yaml`, e não
  numa tabela.
- **`version`:** trava otimista (`@Version`). Se a cliente autorizar e a
  receptora revogar ao mesmo tempo, uma das duas gravações falha em vez de
  uma apagar a outra.
- **Permissões numa tabela à parte** (e não um texto separado por vírgula):
  a chave primária impede repetição e cada linha é um valor do enum.
- **Sem `rejection_reason` como `CHECK`:** a lista de motivos pode mudar,
  porque a versão atual do swagger ainda não foi conferida (8.5); o enum no
  Java é quem valida.

### 3.2 Entidade e enums (auth-server, pacote `consent`)

```java
@Entity
@Table(name = "consent")
public class Consent {
    @Id @GeneratedValue(strategy = GenerationType.UUID) UUID id;
    String clientId;
    String cpf;
    @Enumerated(EnumType.STRING) ConsentStatus status;
    Instant expirationDateTime;
    @Enumerated(EnumType.STRING) ConsentActor rejectedBy;
    @Enumerated(EnumType.STRING) RejectionReason rejectionReason;
    Instant statusUpdatedAt;
    Instant createdAt;            // vem do Clock, e não do @CreationTimestamp: a regra dos 60 min depende dele
    @Version long version;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "consent_permission", joinColumns = @JoinColumn(name = "consent_id"))
    @Column(name = "permission")
    @Enumerated(EnumType.STRING)
    Set<ConsentPermission> permissions;

    // Histórico só de inclusão (2.13): cada transição acrescenta uma linha, nada é alterado nem apagado.
    @OneToMany(mappedBy = "consent", cascade = CascadeType.PERSIST)
    @OrderBy("changedAt")
    List<ConsentStatusChange> history;

    // Transições: authorise(now), reject(by, reason, now), revoke(now), expireIfNeeded(now)
    // Todas passam por um método privado changeStatus(to, actor, reason, now), que muda o status
    // e acrescenta a linha do histórico: não há como mudar o status sem registrar.
    // Consultas: isActive(now), belongsTo(clientId), isFor(cpf), grantedScopes()
}

@Entity
@Table(name = "consent_status_history")
public class ConsentStatusChange {
    @Id @GeneratedValue(strategy = GenerationType.UUID) UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "consent_id") Consent consent;
    @Enumerated(EnumType.STRING) ConsentStatus fromStatus;   // null na criação
    @Enumerated(EnumType.STRING) ConsentStatus toStatus;
    @Enumerated(EnumType.STRING) ConsentActor changedBy;
    @Enumerated(EnumType.STRING) RejectionReason rejectionReason;   // só quando toStatus = REJECTED
    Instant changedAt;

    // Sem setters: o construtor (protegido no pacote) é chamado só pelo Consent.
}
```

| Enum | Valores |
| --- | --- |
| `ConsentStatus` | `AWAITING_AUTHORISATION`, `AUTHORISED`, `REJECTED` |
| `ConsentPermission` | `ACCOUNTS_READ`, `ACCOUNTS_BALANCES_READ`, `ACCOUNTS_TRANSACTIONS_READ` (cada um sabe o seu escopo) |
| `ConsentActor` | `USER` (a cliente), `ASPSP` (a instituição, aqui o `auth-server`), `TPP` (a receptora). Usado no `rejectedBy` e no `changedBy` do histórico |
| `RejectionReason` | `CUSTOMER_MANUALLY_REJECTED`, `CUSTOMER_MANUALLY_REVOKED`, `CONSENT_EXPIRED`, `CONSENT_MAX_DATE_REACHED`, `INTERNAL_SECURITY_REASON` |

O oficial tem também o motivo `CONSENT_TECHNICAL_ISSUE`, que fica de fora: o
projeto não usa Hybrid Flow.

`ConsentUrn`: converte `UUID` ↔ `urn:openfinance-lab:<uuid>` e devolve
`Optional.empty()` para texto que não é uma URN válida.

### 3.3 DTOs (records, contrato em inglês)

**`POST /open-banking/consents/v1/consents`: requisição**

```java
record CreateConsentRequest(@NotNull @Valid CreateConsentData data) {}
record CreateConsentData(
        @NotNull @Valid LoggedUser loggedUser,
        @NotEmpty Set<ConsentPermission> permissions,
        @NotNull Instant expirationDateTime) {}
record LoggedUser(@NotNull @Valid Document document) {}
record Document(@NotBlank String identification, @NotBlank String rel) {}
```

```json
{
  "data": {
    "loggedUser": { "document": { "identification": "52998224725", "rel": "CPF" } },
    "permissions": ["ACCOUNTS_READ", "ACCOUNTS_BALANCES_READ"],
    "expirationDateTime": "2027-06-30T23:59:59Z"
  }
}
```

**Resposta (`201` no POST, `200` no GET)**

```java
record ConsentResponse(ConsentData data) {}
record ConsentData(
        String consentId,
        Instant creationDateTime,
        ConsentStatus status,
        Instant statusUpdateDateTime,
        Set<ConsentPermission> permissions,
        Instant expirationDateTime,
        @JsonInclude(NON_NULL) Rejection rejection) {}
record Rejection(ConsentActor rejectedBy, RejectionReasonResponse reason) {}
record RejectionReasonResponse(RejectionReason code, String additionalInformation) {}
```

```json
{
  "data": {
    "consentId": "urn:openfinance-lab:7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33",
    "creationDateTime": "2026-12-22T14:00:00Z",
    "status": "AWAITING_AUTHORISATION",
    "statusUpdateDateTime": "2026-12-22T14:00:00Z",
    "permissions": ["ACCOUNTS_READ", "ACCOUNTS_BALANCES_READ"],
    "expirationDateTime": "2027-06-30T23:59:59Z"
  }
}
```

O CPF **não volta** na resposta: a receptora já o tem, e o dado pessoal sai
o mínimo possível.

### 3.4 Como um vira o outro

| JSON (DTO) | Entidade `Consent` | Coluna |
| --- | --- | --- |
| `data.loggedUser.document.identification` | `cpf` | `consent.cpf` |
| `data.loggedUser.document.rel` | (só validado: precisa ser `CPF`) | |
| `data.permissions[]` | `permissions` | `consent_permission.permission` |
| `data.expirationDateTime` | `expirationDateTime` | `consent.expiration_date_time` |
| (token da receptora, claim `sub`) | `clientId` | `consent.client_id` |
| `data.consentId` | `ConsentUrn.of(id)` | `consent.id` |
| `data.creationDateTime` | `createdAt` | `consent.created_at` |
| `data.status` | `status` | `consent.status` |
| `data.statusUpdateDateTime` | `statusUpdatedAt` | `consent.status_updated_at` |
| `data.rejection.rejectedBy` | `rejectedBy` | `consent.rejected_by` |
| `data.rejection.reason.code` | `rejectionReason` | `consent.rejection_reason` |
| `data.rejection.reason.additionalInformation` | (texto em português, derivado do código) | |

O `clientId` nunca vem do corpo: vem do token, para uma receptora não criar
consentimento em nome de outra. A conversão fica em
`ConsentResponse.from(Consent)` e `ConsentService.create(clientId, request)`,
como `AccountResponse.from` no banco.

### 3.5 Token e introspecção

Access token depois da autorização (claims relevantes):

```json
{
  "iss": "http://localhost:9000",
  "sub": "ana",
  "aud": "finance-hub",
  "scope": ["openid", "accounts", "balances", "consent:urn:openfinance-lab:7d1f3c2a-..."],
  "cpf": "52998224725",
  "consent_id": "urn:openfinance-lab:7d1f3c2a-..."
}
```

`POST /oauth2/introspect` com o consentimento `AUTHORISED`: os mesmos claims
mais `"active": true`, `client_id`, `token_type`. Com o consentimento
`REJECTED` ou expirado: só `{"active": false}`.

### 3.6 Configuração

`auth-server/application.yaml`, no client `finance-hub`: o grant
`client_credentials` e o escopo `consents`. Client novo:

```yaml
banco-orion:
  registration:
    client-id: banco-orion
    client-secret: "{noop}${BANCO_ORION_CLIENT_SECRET}"
    client-authentication-methods:
      - client_secret_basic
    authorization-grant-types:
      - client_credentials
```

`banco-orion/application.yaml`, no lugar do `jwt.issuer-uri`:

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        opaquetoken:
          introspection-uri: http://localhost:9000/oauth2/introspect
          client-id: banco-orion
          client-secret: ${BANCO_ORION_CLIENT_SECRET}
```

`.env.example`: `BANCO_ORION_CLIENT_SECRET=troque-este-segredo`.

---

## 4. Passo a passo da implementação

Cada linha é um PR, com um assunto. O sistema continua funcionando ao fim de
cada um.

| PR | Branch | Título (vira o commit na `main`) | Conteúdo |
| --- | --- | --- | --- |
| 1 | `docs/spec-consentimento` | `docs: adiciona a spec e o ADR do consentimento` | Esta spec e o ADR-0004 (2.1 a 2.7 resumidos) |
| 2 | `feat/entidade-consent` | `feat(auth-server): cria a entidade de consentimento` | `V3`, `V4`, `Consent`, enums, `ConsentUrn`, `ConsentRepository`. Sem API |
| 3 | `feat/historico-consentimento` | `feat(auth-server): registra o histórico de estados do consentimento` | `V5`, `ConsentStatusChange`, `changeStatus(...)` no `Consent`, a linha da criação (2.13) |
| 4 | `refactor/filter-chains-auth-server` | `refactor(auth-server): declara as cadeias de segurança explicitamente` | As três `SecurityFilterChain` (2.10), sem mudar comportamento |
| 5 | `feat/api-consentimento` | `feat(auth-server): adiciona a criação e a consulta do consentimento` | `POST` e `GET`, DTOs, `ConsentService`, bean `Clock`, erros, `client_credentials` e `consents` no `finance-hub` |
| 6 | `feat/revogacao-consentimento` | `feat(auth-server): adiciona a revogação do consentimento` | `DELETE` |
| 7 | `feat/escopo-consent` | `feat(auth-server): exige o consentimento no pedido de autorização` | Validador do escopo `consent:` (2.4) e o script `obter-token.ps1` passando a criar o consentimento antes (sem isso, o script quebra) |
| 8 | `feat/tela-consentimento` | `feat(auth-server): adiciona a tela de consentimento` | Thymeleaf (página no Notion antes), `ConsentPageController`, template, `ConsentDecisionCustomizer` |
| 9 | `feat/claim-consent-id` | `feat(auth-server): acrescenta o consent_id no access token` | `ConsentClaimCustomizer` e `TokenCustomizerConfig` (2.11) |
| 10 | `feat/introspeccao-consentimento` | `feat(auth-server): considera o consentimento na introspecção` | `ConsentAwareIntrospectionProvider`, client `banco-orion`, `.env.example` |
| 11 | `feat/banco-orion-introspeccao` | `feat(banco-orion): valida o token por introspecção` | `opaqueToken`, exigência do `consent_id`, controller lendo o `OAuth2AuthenticatedPrincipal`, testes com `opaqueToken()` |
| 12 | `docs/readme-consentimento` | `docs: documenta o fluxo de consentimento` | README: fluxo, tabelas `consent`, `consent_permission` e `consent_status_history` no diagrama, como testar, a simplificação 2.2 |

Observações:

- **PR 7 junta o validador e o script** porque o script é a forma de testar
  o validador à mão e deixaria de funcionar sem a mudança.
- **Entre o PR 7 e o PR 8**, a tela ainda é a padrão do SAS (mostrando o
  escopo `consent:` cru) e o status não muda para `AUTHORISED`. É aceitável
  por pouco tempo, mas se você preferir, 7 e 8 podem ir juntos, num PR maior.
  Como a tela padrão tem uma caixa por escopo, a cliente ainda pode desmarcar o
  `consent:` e gerar um token de dados sem ele. O PR 8 fecha isso, com a tela sem
  caixas e a conferência no `POST`.
- **O histórico (PR 3) vem logo depois da entidade** porque toda transição
  passa a gravá-lo. Nos PRs seguintes, cada transição nova já nasce
  registrando a sua linha.
- **Até o PR 11**, o banco continua aceitando o JWT por validação local, e a
  revogação ainda não tem efeito no banco. O efeito completo só aparece ao
  fim do PR 11.

---

## 5. Plano de testes, por camada

### auth-server

| Camada | Tipo | O que cobre |
| --- | --- | --- |
| `Consent` (domínio) | Unitário puro, sem Mockito | Todas as transições da tabela 2.9, as recusas a partir de `REJECTED`, `expireIfNeeded` nos dois prazos, `grantedScopes()`, `isFor(cpf)`; em cada transição, a linha do histórico com `from`, `to`, `changedBy` e motivo certos (2.13); transição recusada não acrescenta linha |
| `ConsentPermission` e `ConsentUrn` | Unitário | Mapeamento permissão → escopo; URN de ida e volta; URN inválida |
| `ConsentService` | Mockito (`ConsentRepository`), `Clock.fixed` | Criação (datas, agrupamento, CPF), consulta de outro client, revogação, expiração gravada na leitura |
| `ConsentRepository` | `@DataJpaTest` + Testcontainers | Grava e lê com as permissões; `CHECK` de status, de CPF e de rejeição; trava otimista (`@Version`); o histórico gravado em cascata e lido em ordem de `changed_at`; os `CHECK` da `consent_status_history` |
| `ConsentController` | `@WebMvcTest` com `@Import(ConsentApiSecurityConfig.class)` e `jwt()` com `SCOPE_consents` | Status, `ProblemDetail`, `401`, `403`, validação do corpo, `clientId` vindo do token |
| `ConsentScopeValidator` | Mockito | Cada regra de 2.4 |
| `ConsentDecisionCustomizer` | Mockito | Autoriza, recusa, CPF diferente, consentimento já rejeitado |
| `ConsentPageController` | `@WebMvcTest` com usuário logado (`user("ana")`) | Renderiza as permissões em português, CPF mascarado, erro de CPF diferente |
| `ConsentClaimCustomizer` e `TokenCustomizerConfig` | Mockito, como o `CpfClaimCustomizerTest` | Claim acrescentado, ausente sem `consent:`, ordem dos dois customizadores |
| `ConsentAwareIntrospectionProvider` | Mockito (provider padrão como mock) | Ativo e `AUTHORISED`; `REJECTED`; expirado; token sem `consent_id`; já inativo |
| Fluxo completo | `@SpringBootTest(RANDOM_PORT)` + Testcontainers + `RestClient` | `client_credentials` → `POST` → `/authorize` (com login por sessão no teste) → token → introspecção ativa → `DELETE` → introspecção inativa |
| Cadeias de segurança (PR 4) | `@SpringBootTest` | Discovery, `/login`, `/oauth2/token` e issuer continuam iguais |

O `@WebMvcTest` do `auth-server` importa só a cadeia 2 (a da API), que o PR 4
separou na classe `ConsentApiSecurityConfig`. Com as três na mesma classe, o
`@Import` criaria também a cadeia 1, que exige beans do servidor de autorização
ausentes nesse tipo de teste. O `JwtDecoder` entra como `@MockitoBean`.

### banco-orion

| Camada | Tipo | O que cobre |
| --- | --- | --- |
| `AccountController` | `@WebMvcTest` com `@Import(SecurityConfig.class)` e `opaqueToken()` | Os testes atuais, trocando `jwt()` por `opaqueToken().attributes(...)`; sem `consent_id`: `403`; sem `cpf`: `403` |
| `SecurityConfig` com introspecção | `@SpringBootTest(RANDOM_PORT)` + Testcontainers, com um `auth-server` falso (o `HttpServer` do JDK) | Os casos B1 a B5 com HTTP de verdade: `active: false` vira `401`; `auth-server` fora do ar, travado ou recusando o banco vira `503` |

---

## 6. Casos de teste (Dado / Quando / Então)

### 6.1 Criação (`POST /open-banking/consents/v1/consents`)

**C1. Cria o consentimento**
- **Dado** um token `client_credentials` do `finance-hub` com o escopo `consents`
- **Quando** ele envia CPF `52998224725`, permissões `ACCOUNTS_READ` e `ACCOUNTS_BALANCES_READ` e expiração daqui a 6 meses
- **Então** responde `201`, com `consentId` no formato `urn:openfinance-lab:<uuid>`, status `AWAITING_AUTHORISATION`, `creationDateTime` igual a `statusUpdateDateTime`, sem `rejection` e sem o CPF

**C2. Guarda o client do token, e não um do corpo**
- **Dado** um token do `finance-hub`
- **Quando** cria um consentimento
- **Então** a linha gravada tem `client_id = finance-hub`

**C3. Sem token**
- **Dado** nenhum cabeçalho `Authorization`
- **Quando** envia o `POST`
- **Então** responde `401`

**C4. Token sem o escopo `consents`**
- **Dado** um token da Ana com `accounts`
- **Quando** envia o `POST`
- **Então** responde `403`

**C5. Corpo sem `data`, sem permissões ou sem expiração**
- **Dado** um token válido
- **Quando** envia `{}`, ou `permissions: []`, ou sem `expirationDateTime`
- **Então** responde `400` em `ProblemDetail`, e nada é gravado

**C6. Permissão desconhecida**
- **Dado** um token válido
- **Quando** envia `permissions: ["LOANS_READ"]`
- **Então** responde `400` (o Jackson não converte para o enum)

**C7. Expiração no passado**
- **Dado** o relógio em `2026-12-22T14:00:00Z`
- **Quando** envia `expirationDateTime: 2026-12-22T13:59:59Z`
- **Então** responde `422`, com o título "Consentimento inválido" e a mensagem de que a data precisa estar no futuro

**C8. Expiração além de 12 meses**
- **Dado** o relógio em `2026-12-22T14:00:00Z`
- **Quando** envia `expirationDateTime: 2027-12-22T14:00:01Z`
- **Então** responde `422`

**C9. Agrupamento de permissões**
- **Dado** um token válido
- **Quando** envia só `ACCOUNTS_BALANCES_READ`
- **Então** responde `422` com `code: COMBINACAO_PERMISSOES_INCORRETA`, explicando que ela exige `ACCOUNTS_READ`

**C10. CPF inválido ou `rel` diferente de `CPF`**
- **Dado** um token válido
- **Quando** envia `identification: "123"` ou `rel: "CNPJ"`
- **Então** responde `422`

**C11. CPF que não existe no auth-server**
- **Dado** um CPF válido de 11 dígitos sem usuário
- **Quando** envia o `POST`
- **Então** responde `201` (não revela quem é cliente); a autorização é que vai falhar

**C12. Token de uma usuária com o escopo `consents`**
- **Dado** um token `authorization_code` da Ana (`sub = ana`, `aud = finance-hub`) com o escopo `consents`
- **Quando** envia o `POST` ou o `GET`
- **Então** responde `403`, e nada é gravado (2.3)

### 6.2 Consulta (`GET /consents/{consentId}`)

**G1. Consulta o próprio consentimento**
- **Dado** um consentimento criado pelo `finance-hub`
- **Quando** o `finance-hub` faz o `GET`
- **Então** responde `200` com os mesmos dados da criação

**G2. Consentimento de outro client**
- **Dado** um consentimento criado pelo client `outro-client`
- **Quando** o `finance-hub` faz o `GET`
- **Então** responde `404`, igual a um id que não existe

**G3. URN malformada**
- **Dado** um token válido
- **Quando** faz `GET /consents/abc`
- **Então** responde `404`

**G4. Expira na leitura**
- **Dado** um consentimento `AWAITING_AUTHORISATION` criado há 61 minutos
- **Quando** faz o `GET`
- **Então** responde `200` com status `REJECTED`, `rejectedBy: ASPSP`, `reason.code: CONSENT_EXPIRED`, e a linha no banco foi atualizada

**G5. Chega à data máxima**
- **Dado** um consentimento `AUTHORISED` com `expirationDateTime` 1 segundo no passado
- **Quando** faz o `GET`
- **Então** responde `REJECTED` com `CONSENT_MAX_DATE_REACHED`

**G6. Ainda dentro dos 60 minutos**
- **Dado** um consentimento `AWAITING_AUTHORISATION` criado há 59 minutos
- **Quando** faz o `GET`
- **Então** continua `AWAITING_AUTHORISATION`

### 6.3 Revogação (`DELETE /consents/{consentId}`)

**D1. Revoga um consentimento autorizado**
- **Dado** um consentimento `AUTHORISED` do `finance-hub`
- **Quando** o `finance-hub` faz o `DELETE`
- **Então** responde `204`, e o `GET` mostra `REJECTED`, `rejectedBy: USER`, `CUSTOMER_MANUALLY_REVOKED`

**D2. Cancela um consentimento ainda não autorizado**
- **Dado** um consentimento `AWAITING_AUTHORISATION`
- **Quando** faz o `DELETE`
- **Então** responde `204`, e o motivo é `CUSTOMER_MANUALLY_REJECTED`

**D3. Revoga duas vezes**
- **Dado** um consentimento já `REJECTED`
- **Quando** faz o `DELETE`
- **Então** responde `422` com `code: CONSENTIMENTO_EM_STATUS_REJEITADO`, e o motivo original não muda

**D4. Revoga o de outro client**
- **Dado** um consentimento de `outro-client`
- **Quando** o `finance-hub` faz o `DELETE`
- **Então** responde `404`, e o consentimento continua como estava

**D5. Revogação concorrente com a autorização**
- **Dado** duas cópias do mesmo consentimento carregadas com a mesma `version`
- **Quando** uma grava `AUTHORISED` e a outra grava `REJECTED`
- **Então** a segunda gravação falha com `OptimisticLockException` (teste no `@DataJpaTest`)

**D6. Revoga um consentimento vencido**
- **Dado** um consentimento `AWAITING_AUTHORISATION` criado há 61 minutos
- **Quando** faz o `DELETE`
- **Então** responde `422` com `code: CONSENTIMENTO_EM_STATUS_REJEITADO`, e o consentimento fica gravado como `REJECTED`, `ASPSP`, `CONSENT_EXPIRED`

### 6.4 Pedido de autorização (`GET /oauth2/authorize`)

**A1. Pedido válido leva ao login**
- **Dado** um consentimento `AWAITING_AUTHORISATION` do `finance-hub` com `ACCOUNTS_READ` e `ACCOUNTS_BALANCES_READ`
- **Quando** a cliente abre `/oauth2/authorize` com `scope=openid accounts balances consent:<urn>`
- **Então** é levada ao `/login`

**A2. Escopos de dados sem consentimento**
- **Dado** o client `finance-hub`
- **Quando** pede `scope=openid accounts` sem `consent:`
- **Então** volta para o `redirect_uri` com `error=invalid_scope`

**A3. Dois escopos `consent:`**
- **Quando** pede dois `consent:` diferentes
- **Então** `invalid_scope`

**A4. Consentimento inexistente, de outro client, já `AUTHORISED`, `REJECTED` ou expirado**
- **Quando** pede com essa URN
- **Então** `invalid_scope` em todos os casos

**A5. Escopos diferentes das permissões**
- **Dado** um consentimento só com `ACCOUNTS_READ`
- **Quando** pede `accounts transactions consent:<urn>`, ou só `consent:<urn>`
- **Então** `invalid_scope`

### 6.5 Tela e decisão

**T1. Mostra o consentimento**
- **Dado** a Ana logada e um consentimento com o CPF dela
- **Quando** chega a `/oauth2/consent`
- **Então** vê o nome do client, "Dados das contas" e "Saldos", a data de expiração e o CPF mascarado (`529.***.***-25`)

**T2. Autoriza**
- **Dado** a tela de T1
- **Quando** clica em **Autorizar**
- **Então** volta para o `redirect_uri` com `code`, e o consentimento está `AUTHORISED` com `statusUpdateDateTime` atualizado

**T3. Recusa**
- **Dado** a tela de T1
- **Quando** clica em **Recusar**
- **Então** volta para o `redirect_uri` com `error=access_denied`, e o consentimento está `REJECTED`, `USER`, `CUSTOMER_MANUALLY_REJECTED`

**T4. CPF diferente na tela**
- **Dado** um consentimento com o CPF do Bruno e a Ana logada
- **Quando** chega a `/oauth2/consent`
- **Então** vê uma mensagem de erro, sem os botões

**T5. CPF diferente no POST direto**
- **Dado** o mesmo cenário de T4
- **Quando** alguém envia o `POST /oauth2/authorize` sem passar pela tela
- **Então** recebe `access_denied`, e o consentimento fica `REJECTED`, `ASPSP`, `INTERNAL_SECURITY_REASON`

**T6. Revogado entre a tela e o clique**
- **Dado** a tela aberta e a receptora revogando o consentimento
- **Quando** a Ana clica em **Autorizar**
- **Então** recebe `access_denied`, e o consentimento continua `REJECTED` com o motivo da revogação

### 6.6 Token

**K1. Claim `consent_id`**
- **Dado** um consentimento autorizado
- **Quando** a receptora troca o code pelo token
- **Então** o access token tem `consent_id` igual à URN e `cpf` da Ana

**K2. id_token sem `consent_id`**
- **Então** o id_token não tem `consent_id`

**K3. Token de `client_credentials`**
- **Dado** o pedido `grant_type=client_credentials&scope=consents`
- **Então** o token não tem `consent_id` nem `cpf`

**K4. Refresh mantém o consentimento**
- **Dado** um refresh token de um consentimento autorizado
- **Quando** é trocado por um access token novo
- **Então** o novo token tem o mesmo `consent_id`

### 6.7 Introspecção

**I1. Ativo**
- **Dado** um token de um consentimento `AUTHORISED`
- **Quando** o `banco-orion` envia o token para `/oauth2/introspect`
- **Então** `active: true`, com `scope`, `cpf` e `consent_id`

**I2. Revogado**
- **Dado** o consentimento do token revogado
- **Então** `active: false`, sem nenhum outro claim

**I3. Expirado**
- **Dado** o consentimento do token passou da `expirationDateTime`
- **Então** `active: false`, e o consentimento fica `REJECTED` com `CONSENT_MAX_DATE_REACHED`

**I4. Token expirado por tempo**
- **Dado** um access token vencido, com o consentimento `AUTHORISED`
- **Então** `active: false` (decisão do provider padrão; o consentimento nem é consultado)

**I5. Sem autenticação do client**
- **Quando** alguém chama `/oauth2/introspect` sem `Authorization: Basic`
- **Então** responde `401`

### 6.8 Histórico de estados

**H1. A criação abre o histórico**
- **Dado** um consentimento recém-criado pelo `finance-hub`
- **Quando** o histórico é lido no banco de dados
- **Então** há uma linha: `from_status` vazio, `to_status = AWAITING_AUTHORISATION`, `changed_by = TPP`, sem motivo

**H2. O ciclo completo fica registrado**
- **Dado** um consentimento criado, autorizado pela Ana e revogado pela receptora
- **Quando** o histórico é lido
- **Então** há três linhas, nesta ordem: `null → AWAITING_AUTHORISATION` (`TPP`), `AWAITING_AUTHORISATION → AUTHORISED` (`USER`), `AUTHORISED → REJECTED` (`USER`, `CUSTOMER_MANUALLY_REVOKED`)

**H3. A expiração na leitura também é registrada**
- **Dado** um consentimento `AWAITING_AUTHORISATION` criado há 61 minutos
- **Quando** a receptora faz o `GET`
- **Então** o histórico ganha a linha `AWAITING_AUTHORISATION → REJECTED` (`ASPSP`, `CONSENT_EXPIRED`), com `changed_at` igual ao `statusUpdateDateTime`

**H4. Transição recusada não deixa rastro falso**
- **Dado** um consentimento já `REJECTED`
- **Quando** a receptora faz o `DELETE` e recebe `422`
- **Então** o histórico continua com as mesmas linhas de antes

**H5. Leituras não gravam linha**
- **Dado** um consentimento `AUTHORISED` dentro do prazo
- **Quando** a receptora faz dois `GET` e o banco faz duas introspecções
- **Então** o histórico não muda

**H6. O banco recusa uma linha incoerente**
- **Dado** o `@DataJpaTest`
- **Quando** se tenta gravar uma linha com `to_status = AUTHORISED` e `rejection_reason` preenchido
- **Então** o PostgreSQL recusa pela `ck_consent_status_history_rejection`

### 6.9 banco-orion

**B1. Lê com consentimento válido**
- **Dado** introspecção `active: true`, com `SCOPE_accounts`, `cpf` e `consent_id`
- **Quando** chama `GET /accounts`
- **Então** responde `200` com as contas da Ana

**B2. Lê depois da revogação**
- **Dado** introspecção `active: false`
- **Quando** chama qualquer rota
- **Então** responde `401`

**B3. Token sem `consent_id`**
- **Dado** introspecção ativa sem `consent_id`
- **Então** responde `403`, com o título "Consentimento não identificado"

**B4. Escopo que o consentimento não dá**
- **Dado** um token só com `accounts`
- **Quando** chama `/balances`
- **Então** responde `403` (regra atual, sem mudança)

**B5. auth-server fora do ar**
- **Dado** a introspecção sem resposta
- **Quando** chama qualquer rota
- **Então** responde `503` em `ProblemDetail`, com o título "Serviço de autorização indisponível", sem dados, e o log mostra o erro de conexão

---

## 7. Teste manual

### 7.1 Preparação

1. `.env` com `BANCO_ORION_CLIENT_SECRET` (novo) além das variáveis atuais.
2. `docker compose up -d`.
3. `auth-server` no perfil `dev` (a usuária `ana`, CPF `52998224725`) e
   `banco-orion` no ar.

Objetos usados:

| Objeto | Valor |
| --- | --- |
| Cliente | `ana`, CPF `52998224725` (existe no banco-orion e no auth-server) |
| CPF de outra pessoa (casos T4 e T5) | o do Bruno no `V4__insere_dados_iniciais.sql` do banco-orion; ele não tem usuário no auth-server, o que já basta para T4 |
| Receptora | client `finance-hub`, segredo `FINANCE_HUB_CLIENT_SECRET` |
| Banco | client `banco-orion`, segredo `BANCO_ORION_CLIENT_SECRET` |
| `redirect_uri` | `http://127.0.0.1:8090/authorized` |

### 7.2 Passo a passo (PowerShell)

O script `obter-token.ps1` (PR 7) fará os passos 1 a 4 sozinho. Abaixo, à
mão, para entender cada um.

**1. Token da receptora (`client_credentials`)**

```powershell
$hubSecret = Read-Host 'Segredo do finance-hub'
$basicHub = [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes("finance-hub:$hubSecret"))
$cc = Invoke-RestMethod -Method Post -Uri http://localhost:9000/oauth2/token `
    -Headers @{ Authorization = "Basic $basicHub" } `
    -Body @{ grant_type = 'client_credentials'; scope = 'consents' }
$ccToken = $cc.access_token
```

**2. Cria o consentimento**

```powershell
$body = @{
    data = @{
        loggedUser = @{ document = @{ identification = '52998224725'; rel = 'CPF' } }
        permissions = @('ACCOUNTS_READ', 'ACCOUNTS_BALANCES_READ')
        expirationDateTime = (Get-Date).ToUniversalTime().AddMonths(6).ToString('yyyy-MM-ddTHH:mm:ssZ')
    }
} | ConvertTo-Json -Depth 5
$consent = Invoke-RestMethod -Method Post -Uri http://localhost:9000/open-banking/consents/v1/consents `
    -Headers @{ Authorization = "Bearer $ccToken" } -ContentType 'application/json' -Body $body
$consentId = $consent.data.consentId
$consent.data   # status: AWAITING_AUTHORISATION
```

**3. Autorização no navegador:** o mesmo fluxo do script atual, com
`scope = "openid accounts balances consent:$consentId"`. Entre como `ana`,
confira a tela e clique em **Autorizar**.

**4. Troca do code pelo token:** como no script atual. Com `-ShowClaims`,
confira `cpf` e `consent_id`.

**5. Introspecção, como o banco faz**

```powershell
$orionSecret = Read-Host 'Segredo do banco-orion'
$basicOrion = [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes("banco-orion:$orionSecret"))
Invoke-RestMethod -Method Post -Uri http://localhost:9000/oauth2/introspect `
    -Headers @{ Authorization = "Basic $basicOrion" } -Body @{ token = $accessToken }
# active: True, com cpf e consent_id
```

**6. Lê os dados:** no Swagger (`http://localhost:8080/swagger-ui.html`),
**Authorize** com o token, `GET /accounts`: `200`.

**7. Revoga**

```powershell
$urn = [Uri]::EscapeDataString($consentId)
Invoke-RestMethod -Method Delete -Uri "http://localhost:9000/open-banking/consents/v1/consents/$urn" `
    -Headers @{ Authorization = "Bearer $ccToken" }
Invoke-RestMethod -Uri "http://localhost:9000/open-banking/consents/v1/consents/$urn" `
    -Headers @{ Authorization = "Bearer $ccToken" } | Select-Object -ExpandProperty data
# status: REJECTED, rejection.reason.code: CUSTOMER_MANUALLY_REVOKED
```

**8. Confere o efeito:** repita o passo 5 (`active: False`) e o passo 6
(`401`), com o mesmo token, ainda dentro do prazo.

**9. Confere o histórico no banco de dados.** Troque `<usuário>` pelo
`AUTH_DB_USER` do seu `.env` e `<uuid>` pela parte final do `consentId`:

```powershell
docker exec -it postgres-auth psql -U <usuário> -d auth_server -c "SELECT from_status, to_status, changed_by, rejection_reason, changed_at FROM consent_status_history WHERE consent_id = '<uuid>' ORDER BY changed_at;"
```

Esperado: as três linhas do caso H2.

### 7.3 Roteiros de erro para fazer à mão

| Roteiro | Como provocar | Esperado |
| --- | --- | --- |
| Recusa | No passo 3, clique em **Recusar** | URL com `error=access_denied`; `GET` mostra `CUSTOMER_MANUALLY_REJECTED` |
| Sem consentimento | Rode o fluxo com `scope=openid accounts` | URL com `error=invalid_scope` |
| Consentimento reusado | Repita o passo 3 com o mesmo `consentId` já autorizado | `invalid_scope` |
| Expiração de 60 minutos | Crie e espere 61 minutos (ou rode com um `Clock` adiantado no teste) | `GET` mostra `CONSENT_EXPIRED` |
| Escopo errado | No passo 3, peça `transactions` com um consentimento sem `ACCOUNTS_TRANSACTIONS_READ` | `invalid_scope` |
| auth-server fora do ar | Pare o auth-server e chame o banco | `503`, erro de conexão no log do banco |

---

## 8. Riscos e pontos em aberto

### Riscos técnicos (confirmar no PR em que aparecem)

| Risco | Impacto | Como confirmar ou mitigar |
| --- | --- | --- |
| ~~Na recusa, o customizador do consentimento talvez não rode antes do SAS lançar `access_denied`~~ **Não aconteceu (PR 8)** | Nenhum: o `REJECTED` é gravado, e o `access_denied` vem depois | O plano B (uma rota própria para o botão **Recusar**) não foi necessário. O `ConsentDecisionFlowTest` falha se isso mudar |
| O SAS lembra, em memória, os escopos que a cliente já aprovou, e os soma aos do `POST` (**confirmado no PR 8**) | Na segunda autorização da Ana, uma recusa (nenhum escopo enviado) virava um code, e não `access_denied` | Resolvido no `ConsentDecisionCustomizer`: ele olha só o que veio no clique e, na recusa, apaga os escopos somados (2.5). O `ConsentDecisionFlowTest` cobre a recusa depois de uma autorização |
| ~~A autoconfiguração do Boot deixa de criar `JWKSource` e `JwtDecoder` quando declaramos a cadeia do SAS~~ **Não aconteceu (PR 4)** | Nenhum: a cadeia 2 (API) valida o token com os beans do Boot | Os dois vêm da `OAuth2AuthorizationServerJwtAutoConfiguration`, que não depende das cadeias. O `SecurityFilterChainsTest` e o `ConsentApiSecurityTest` falham se eles sumirem |
| As autorizações do SAS ficam em memória | Reiniciar o `auth-server` invalida todos os tokens (a introspecção passa a dizer `active: false`), mas os consentimentos continuam `AUTHORISED` no PostgreSQL | Aceitável na Fase 1; documentar no README. Fase 2: `JdbcOAuth2AuthorizationService` |
| Consentimento órfão depois de um reinício | O consentimento continua `AUTHORISED`, mas a receptora perdeu o token e o refresh token, e o validador (2.4) só aceita `AWAITING_AUTHORISATION`: ninguém consegue usá-lo, e o `GET` o mostra como válido até a revogação ou a `expirationDateTime` | Fase 1: a receptora revoga o antigo e cria um novo (o script e o README explicam). Fase 2: `JdbcOAuth2AuthorizationService` e uma chave de assinatura fixa, para os tokens sobreviverem ao reinício |
| Chave de assinatura gerada a cada subida (**confirmado no PR 4**) | Sem chave configurada, o Spring Boot gera um par RSA e um `kid` novos a cada subida. Um JWT assinado antes do reinício deixa de conferir com o JWKS novo, mesmo dentro do prazo e antes da introspecção | Aceitável na Fase 1: depois de reiniciar, a receptora pede um token novo. Confirmado comparando o JWKS de duas subidas. Fase 2: uma `JWKSource` com chave fixa, junto com o item acima |
| Uma chamada de introspecção por requisição | Latência e dependência forte do `auth-server` | Aceitável na Fase 1. Fase 2: cache curto no banco, medindo o efeito na revogação |
| Qualquer client autenticado pode introspectar qualquer token no SAS | A receptora poderia introspectar tokens | Aceitável na Fase 1; registrar como ponto de evolução |
| O `history` do `Consent` é `LAZY`, e o `open-in-view` é `false` | Fora de uma transação, a entidade está desconectada do banco: uma transição lança `LazyInitializationException` ao acrescentar a linha do histórico, e o novo status não seria gravado | Toda transição acontece dentro de uma transação: método `@Transactional` no service, que carrega o `Consent` com `findById` ali dentro. Vale também para a leitura, porque o `expireIfNeeded` pode mudar o status |
| Usuária com o login igual ao id de um client (`finance-hub`) | O token dela teria `sub` igual ao `aud` e passaria pela regra de 2.3 | Não acontece na Fase 1: não há cadastro, e a única usuária criada é a `ana`. Se houver cadastro, recusar logins iguais ao id de um client |
| Expiração calculada na leitura | Consentimentos que ninguém lê ficam com o status antigo no banco | Aceitável: o estado lido é sempre o certo. Relatórios futuros precisam aplicar a mesma regra |
| Sem `BANCO_ORION_CLIENT_SECRET` no `.env`, o `auth-server` e o `banco-orion` sobem do mesmo jeito (**confirmado nos PRs 10 e 11**) | O segredo do client vira o próprio texto `${BANCO_ORION_CLIENT_SECRET}`, que está no repositório. Vale também para o `FINANCE_HUB_CLIENT_SECRET` | Fase 1: definir as variáveis do `.env.example`. Antes do deploy (Fase 4): impedir a subida sem os segredos |
| O refresh token não tem `consent_id` | Depois da revogação, a introspecção dele continua `active: true`, e ele ainda gera access tokens, que já nascem inativos para o banco | Aceitável na Fase 1: nenhum dado sai. Evolução: recusar o refresh quando o consentimento não vale |
| A mudança de `jwt()` para `opaqueToken()` mexe em todos os testes do controller do banco | PR 11 maior | O PR 11 é só isso |
| `B5`: sem tratamento, o banco responde `401` quando a introspecção falha (**medido no PR 11**) | A falha é um `500`, mas o despacho para `/error` também exige token e a troca por `401`: a receptora acharia que o token é inválido | Resolvido no PR 11: o `IntrospectionFailureHandler` responde `503` em `ProblemDetail`. O `IntrospectionSecurityTest` falha se isso mudar |

### Pontos em aberto (decisões para depois)

1. **Consentimento por banco.** Com o `banco-vega`, um consentimento
   autorizado para o Orion não deveria ler o Vega. Opções: um campo
   `institution` no consentimento, ou o `aud` do token (resource indicators,
   RFC 8707). Decidir antes da Fase 2.
2. **Escolha das contas.** No OFB, a cliente escolhe quais contas
   compartilha. Aqui, o consentimento cobre todas as contas do CPF. Para
   escolher, o `auth-server` teria que perguntar ao banco quais contas
   existem.
3. **Consentimento sem prazo.** O OFB permite em algumas versões; aqui a
   data é obrigatória.
4. **Tela para a cliente revogar.** Ficou de fora por decisão sua; pode
   voltar na Fase 2, junto com o `finance-hub`.
5. **Códigos de motivo e regras de expiração: conferido em 2026-12-23** na
   documentação oficial do Open Finance Brasil (página "Orientações - [DC]
   Consentimento" e swagger).
   - **Confirmados:** o prazo de 60 minutos, os estados, `REJECTED` como
     estado final, a grafia dos 5 códigos de motivo e os valores de
     `rejectedBy` (`USER`, `ASPSP`, `TPP`).
   - **De fora:** `CONSENT_TECHNICAL_ISSUE` existe no oficial, mas o projeto
     não usa Hybrid Flow.
   - **Regras nossas:** o limite de 12 meses na criação (no oficial, ele
     aparece na renovação); e o `rejectedBy` e o motivo do `DELETE`, que o
     oficial não escreve (2.9).
   - **Ainda não conferido:** os enums vêm do swagger v2.2.0; a versão atual
     é a v3.4.0.
6. **PRs 7 e 8 juntos ou separados** (seção 4).
7. **Listar consentimentos** (`GET /consents` da receptora): não há no OFB de
   dados para a receptora; fica de fora, a não ser que o `finance-hub` precise.
8. **Finalidade do consentimento.** A LGPD pede que a cliente saiba para quê
   os dados serão usados (por exemplo, "mostrar o seu saldo consolidado").
   No OFB, quem mostra isso é a receptora, no aplicativo dela, e a API de
   consentimento não tem esse campo. Opções:
   - **deixar como está**, fiel ao OFB: a finalidade fica com o `finance-hub`;
   - **um campo `purpose` nosso** (`VARCHAR(200)`, opcional), enviado no
     `POST` e mostrado na tela de consentimento. Seria uma extensão fora do
     padrão, documentada como tal, e entraria como campo novo opcional, sem
     mudar a versão da API (`docs/VERSIONAMENTO.md`, seção 3).

   A tela do PR 8 saiu sem a finalidade. O campo `purpose` pode entrar depois,
   porque seria opcional.
9. **Expor o histórico pela API.** Na Fase 3, o `ai-gateway` vai precisar
   provar que o consentimento valia no momento de cada acesso. Opções: uma
   rota interna de auditoria no `auth-server`, ou eventos de mudança de
   estado publicados no Kafka (Fase 2), lidos pelo `ai-gateway`.
