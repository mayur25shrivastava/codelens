package com.codelens.common.config;

import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Under the "prod" profile the app refuses to start with an unsafe configuration instead of running quietly. */
@Component
@Profile("prod")
class ProdSettingsGuard {

    ProdSettingsGuard(CodeLensProperties props, Environment env) {
        List<String> problems = ProdSettings.problems(props.auth().mode(), props.auth().cookieSecure(),
                env.getProperty("spring.datasource.password"), props.auth().jwtSecret());
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Unsafe production configuration:\n  - " + String.join("\n  - ", problems));
        }
    }
}
