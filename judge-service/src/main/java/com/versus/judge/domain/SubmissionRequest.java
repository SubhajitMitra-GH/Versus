package com.versus.judge.domain;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** What a player sends when they hit Submit. */
public record SubmissionRequest(
        @NotBlank String problemSlug,
        @NotNull com.versus.judge0.Language language,
        // A generous ceiling that still stops someone posting a megabyte of junk.
        @NotBlank @Size(max = 64_000) String sourceCode,
        @NotBlank @Size(max = 64) String player) {
}
