# ADR-0004: Consentimento no auth-server, conferido pelo banco por introspecção

- **Status:** Aceito
- **Data:** 2026-12-23

## Contexto

Até a Etapa C, o access token valia até expirar, para qualquer conta da
cliente, e ninguém conseguia desfazer a autorização. A tela de
consentimento era a padrão do Spring Authorization Server: aprovava
escopos e não guardava nenhum registro.

O Open Finance Brasil exige três coisas que faltavam: um registro do
consentimento (o que foi pedido, para quem e até quando), o vínculo entre o
token e esse registro, e a revogação com efeito imediato.

## Opções consideradas

1. **Só escopos, com tokens de vida curta:** sem registro; a revogação
   demora até o token expirar.
2. **Consentimento em cada banco, com um servidor de autorização por
   banco:** fiel ao Open Finance Brasil, mas duplica o auth-server.
3. **Consentimento no auth-server central, criado por API antes da
   autorização e conferido pelo banco por introspecção a cada chamada.**

## Decisão

Usar a **opção 3**.

- A receptora cria o consentimento por API (`POST /consents`), com um
  token `client_credentials`, antes de mandar a cliente ao login.
- O pedido de autorização carrega o escopo `consent:{consentId}`, e a
  cliente autoriza ou recusa numa tela própria.
- O access token ganha o claim `consent_id`.
- O banco deixa de validar o JWT sozinho e passa a perguntar ao
  auth-server (`/oauth2/introspect`), que responde `active: false` se o
  consentimento não estiver `AUTHORISED`.

Os detalhes (estados, tabelas, PRs e testes) estão na
[spec do consentimento](../specs/consentimento.md).

## Consequências

**Positivas**

- A revogação vale na chamada seguinte, mesmo com o token no prazo.
- Todo token de dados nasce de um consentimento registrado e auditável.
- Um só lugar cria, autoriza e revoga.

**Negativas e como lidamos com elas**

- **Não é fiel ao Open Finance Brasil,** em que cada banco tem o seu
  servidor de autorização: a simplificação fica declarada no README.
- **Uma chamada ao auth-server por requisição:** aceitável na Fase 1. Na
  Fase 2, um cache curto no banco.
- **Se o auth-server cair, o banco recusa tudo:** é o comportamento
  seguro. Nenhum dado sai sem a conferência.
