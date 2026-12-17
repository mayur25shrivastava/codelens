package com.codelens.auth;

import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Dev-mode stand-in for authentication (codelens.auth.mode=dev). The default mode is jwt. */
@Component
@ConditionalOnProperty(prefix = "codelens.auth", name = "mode", havingValue = "dev")
public class DevUserBootstrap implements CurrentUserProvider, ApplicationRunner {

    public static final UUID DEV_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final JdbcClient jdbc;

    public DevUserBootstrap(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public UUID currentUserId() {
        return DEV_USER_ID;
    }

    /** The password hash is "!" which no password can match, so this account cannot be logged into. */
    @Override
    public void run(ApplicationArguments args) {
        jdbc.sql("insert into users (id, email, password_hash, role) values (:id, 'dev@codelens.local', '!', 'ADMIN') "
                        + "on conflict (id) do nothing")
                .param("id", DEV_USER_ID)
                .update();
    }
}
