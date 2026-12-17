package com.codelens.common.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI codeLensOpenApi(CodeLensProperties props) {
        return new OpenAPI().info(new Info()
                .title("CodeLens API")
                .version(props.version())
                .description("Codebase Q&A assistant (RAG over GitHub repos)"));
    }
}
