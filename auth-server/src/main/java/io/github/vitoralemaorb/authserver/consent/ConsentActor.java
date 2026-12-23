package io.github.vitoralemaorb.authserver.consent;

// Quem mudou o consentimento, com os nomes do Open Finance Brasil.
public enum ConsentActor {
    USER,   // a cliente
    ASPSP,  // a instituição que guarda os dados (aqui, o auth-server)
    TPP     // a receptora
}
