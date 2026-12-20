ALTER TABLE app_user
    ADD COLUMN cpf VARCHAR(11) NOT NULL,
    ADD CONSTRAINT uk_app_user_cpf UNIQUE (cpf),
    ADD CONSTRAINT ck_app_user_cpf_digits CHECK (cpf ~ '^[0-9]{11}$');
