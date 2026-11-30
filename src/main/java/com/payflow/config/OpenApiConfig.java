package com.payflow.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

  @Bean
  public OpenAPI payFlowOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("PayFlow API")
                .description("Payment routing and provider integration API")
                .version("v1"));
  }
}
