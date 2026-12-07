package br.com.roomflow.reservas_ms.config;

import feign.RequestInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Repassa o token de quem chamou o reservas-ms para as chamadas ao usuarios-ms e salas-ms.
 * Assim os outros serviços sabem QUEM está pedindo e aplicam as mesmas regras (por exemplo,
 * o USER 1 consegue consultar o usuário 1, mas não o 2).
 * Funciona porque a chamada Feign roda na mesma thread da requisição (sem @Async).
 */
@Configuration
public class FeignAuthConfig {

    @Bean
    public RequestInterceptor repassarToken() {
        return template -> {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth instanceof JwtAuthenticationToken jwtAuth) {
                template.header("Authorization", "Bearer " + jwtAuth.getToken().getTokenValue());
            }
        };
    }
}
