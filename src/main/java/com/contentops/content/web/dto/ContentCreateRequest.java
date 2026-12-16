package com.contentops.content.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ContentCreateRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 50_000) String body) {
}
