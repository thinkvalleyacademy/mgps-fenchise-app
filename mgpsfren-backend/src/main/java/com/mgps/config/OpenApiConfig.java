package com.mgps.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI description of the REST API, with the JWT bearer scheme so "Authorize" works in Swagger UI. */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI mgpsOpenApi() {
        String scheme = "bearerAuth";
        return new OpenAPI()
            .info(new Info()
                .title("Think Valley Academy Franchise Console API")
                .version("v1")
                .description("Multi-tenant preschool management: schools, academics, students, staff, fees, "
                    + "attendance, exams, communication, reports and the parent portal. "
                    + "Log in with POST /auth/login and paste the access token into Authorize."))
            .components(new Components().addSecuritySchemes(scheme, new SecurityScheme()
                .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
            .addSecurityItem(new SecurityRequirement().addList(scheme));
    }
}
