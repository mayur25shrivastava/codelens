package com.codelens.auth;

import java.util.UUID;

/** Who is calling: the JWT subject in jwt mode, a fixed dev user in dev mode. Call it on the request thread only. */
public interface CurrentUserProvider {
    UUID currentUserId();
}
