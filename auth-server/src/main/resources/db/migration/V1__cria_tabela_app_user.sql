-- V1: cria a tabela de usuários que fazem login no auth-server.
CREATE TABLE app_user (
      id            UUID         NOT NULL,
      username      VARCHAR(50)  NOT NULL,
      password_hash VARCHAR(100) NOT NULL,
      enabled       BOOLEAN      NOT NULL,
      created_at    TIMESTAMPTZ  NOT NULL,

      CONSTRAINT pk_app_user PRIMARY KEY (id),
      CONSTRAINT uk_app_user_username UNIQUE (username)
);