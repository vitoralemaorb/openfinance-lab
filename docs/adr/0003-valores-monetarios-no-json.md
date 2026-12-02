# ADR-0003: Valores monetários como número no JSON

- **Status:** Aceito
- **Data:** 2026-12-02

## Contexto

Os valores são `BigDecimal` no Java e `NUMERIC(19,2)` no banco. Ao virar
JSON, saem como número, e as casas decimais finais desaparecem
(`25.60` vira `25.6`; `500.00` vira `500`).

As APIs do Open Finance Brasil enviam valores como texto, com duas casas
fixas (`"25.60"`), porque muitas linguagens leem números do JSON como
ponto flutuante (`double`), o que pode gerar erros de arredondamento do
lado de quem consome.

## Opções consideradas

1. **Número**, o comportamento padrão do Jackson.
2. **Texto com duas casas fixas**, como no Open Finance Brasil.

## Decisão

Manter a **opção 1** por enquanto. Hoje, só o Swagger consome a API, e o
valor chega correto.

**Revisitar quando o finance-hub (Fase 2) passar a consumir os bancos.**

## Consequências

- **Positiva:** nenhum código a mais; o JSON segue o padrão do Spring.
- **Negativa:** o formato não é fixo (`25.6`, `500`), e clientes que leem
  números como `double` podem perder precisão.
- **Negativa:** o contrato fica diferente do Open Finance Brasil.
