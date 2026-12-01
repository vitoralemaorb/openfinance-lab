package io.github.vitoralemaorb.bancoorion.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(info = @Info(
        title = "Banco Orion API",
        version = "v1",
        description = "API de contas do Banco Orion, um banco fictício do ecossistema Open Finance do openfinance-lab."
))
public class OpenApiConfig {
}
