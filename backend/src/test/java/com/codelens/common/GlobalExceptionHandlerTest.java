package com.codelens.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.codelens.common.error.ApiException;
import com.codelens.common.error.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Pure unit test (no Spring context, no Docker): standalone MockMvc + the real advice. */
class GlobalExceptionHandlerTest {

    @RestController
    static class ThrowingController {
        @GetMapping("/boom/api")
        String api() {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_REPO_URL", "bad url");
        }

        @GetMapping("/boom/unexpected")
        String unexpected() {
            throw new IllegalStateException("secret internal detail");
        }
    }

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void apiExceptionUsesStandardBody() throws Exception {
        mvc.perform(get("/boom/api"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_REPO_URL"))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.message").value("bad url"));
    }

    @Test
    void unexpectedExceptionDoesNotLeakDetails() throws Exception {
        mvc.perform(get("/boom/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("Unexpected server error."));
    }
}
