package com.codelens.repo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SubmitRepoRequest(@NotBlank @Size(max = 300) String url) {}
