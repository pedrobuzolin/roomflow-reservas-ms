package br.com.roomflow.reservas_ms.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {
    public static final String ESQUEMA_BEARER = "bearerAuth";

    @Bean
    public OpenAPI openApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Roomflow - reservas-ms")
                        .version("v1")
                        .description("Criação, consulta e cancelamento de reservas, e consulta de salas disponíveis. Para testar as rotas protegidas, faça login no usuarios-ms "
                                + "(POST /api/v1/auth/login), copie o accessToken, clique em Authorize e cole o token, sem a palavra Bearer."))
                .components(new Components().addSecuritySchemes(ESQUEMA_BEARER,
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(ESQUEMA_BEARER));
    }
}