package com.codelens.auth;

import com.codelens.auth.AuthDtos.MeResponse;
import com.codelens.common.config.CodeLensProperties;
import com.codelens.common.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Who am I. Always present: in dev mode it answers with the dev user, in jwt mode it needs a valid access token. */
@RestController
@RequestMapping("/api/auth")
public class MeController {

    private final CurrentUserProvider currentUser;
    private final UserRepository users;
    private final CodeLensProperties props;

    public MeController(CurrentUserProvider currentUser, UserRepository users, CodeLensProperties props) {
        this.currentUser = currentUser;
        this.users = users;
        this.props = props;
    }

    @GetMapping("/me")
    public MeResponse me() {
        UserRepository.UserRow u = users.findById(currentUser.currentUserId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Sign in to continue."));
        return new MeResponse(u.id(), u.email(), u.role(), props.auth().mode());
    }
}
