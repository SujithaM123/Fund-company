package com.dtcc.intern.demo.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI fcBackendOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Fund Company Backend")
                .version("1.0.0")
                .description("PostgreSQL database-only phase: manual phase triggers (RECEIPT, NAV, EXECUTE, DAILY, ALL), reconciliation "
                        + "and read-only inspection queries. Outgoing messages are stored PENDING in the outbox; "
                        + "no ActiveMQ or webhook delivery in this phase."));
    }
}
