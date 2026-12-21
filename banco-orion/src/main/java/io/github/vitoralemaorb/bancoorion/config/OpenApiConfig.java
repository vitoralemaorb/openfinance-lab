package io.github.vitoralemaorb.bancoorion.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(
        info = @Info(
                title = "Banco Orion API",
                version = "v1",
                description = "API de contas do Banco Orion, um banco fictício do ecossistema Open Finance do openfinance-lab."),
        // Aplica o token a todas as rotas: o Swagger passa a enviá-lo em cada chamada.
        security = @SecurityRequirement(name = OpenApiConfig.BEARER_TOKEN))
// Declara o tipo de segurança da API: é o que faz o botão "Authorize" aparecer.
@SecurityScheme(
        name = OpenApiConfig.BEARER_TOKEN,
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT",
        description = "Access token emitido pelo auth-server (fluxo authorization code + PKCE). Cole só o token, sem a palavra Bearer.")
public class OpenApiConfig {

    static final String BEARER_TOKEN = "bearer-token";
}
