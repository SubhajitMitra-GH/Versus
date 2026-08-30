package com.versus.judge.domain;

import java.math.BigDecimal;
import java.util.List;

/** A problem as stored. The statement and tests come from the problems/ directory. */
public record Problem(
        Long id,
        String slug,
        String title,
        String description,
        String difficulty,
        int rating,
        List<String> tags,
        IoStyle ioStyle,
        BigDecimal timeLimitSeconds,
        int memoryLimitKb,
        int descriptionChars,
        String sourceOrigin,
        String sourceUrl,
        String sourceLicense) {

    /** How the player's code receives its input. */
    public enum IoStyle {
        /** Player writes a whole program that reads stdin and prints stdout. */
        STDIN_STDOUT,
        /** Player fills in a function body; we wrap it in driver code. Not used yet. */
        FUNCTION
    }
}
