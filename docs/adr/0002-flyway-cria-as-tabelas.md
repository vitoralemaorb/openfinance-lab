# ADR-0002: O Flyway cria as tabelas; o Hibernate só valida

- **Status:** Aceito
- **Data:** 2026-12-02

## Contexto

O banco de dados precisa evoluir junto com o código, de forma igual em
todos os ambientes (local, testes e CI).

Num projeto anterior, o esquema era criado pelo Hibernate com
`ddl-auto: update`. Na hora de migrar para o Flyway, as chaves primárias
e estrangeiras tinham nomes gerados automaticamente, diferentes a cada
ambiente, e precisaram ser trocadas à mão.

## Opções consideradas

1. **Hibernate cria e altera as tabelas** (`ddl-auto: update`).
2. **Hibernate recria as tabelas a cada subida** (`ddl-auto: create-drop`).
3. **Flyway cria as tabelas e o Hibernate só valida** (`ddl-auto: validate`).

## Decisão

Usar a **opção 3**. Cada mudança no banco é uma migração SQL versionada
(`V<n>__<descrição>.sql`), e o Hibernate apenas confere, na subida, se as
entidades batem com as tabelas.

## Consequências

**Positivas**

- O banco tem um histórico versionado, revisado em PR como o código.
- Todas as restrições têm nomes definidos pela convenção do projeto.
- Todo ambiente chega exatamente ao mesmo esquema.
- Se uma entidade não bater com a tabela, a aplicação não sobe.

**Negativas e como lidamos com elas**

- **O modelo existe em dois lugares** (SQL e entidade): o `validate`
  avisa se eles divergirem.
- **Uma migração aplicada não pode ser editada** (o checksum muda e a
  aplicação para): correções sempre viram uma migração nova.
- **O `validate` confere a estrutura, e não o comportamento:** regras
  como o saldo inicial e o valor positivo precisam de testes.
