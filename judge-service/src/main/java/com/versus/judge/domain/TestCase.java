package com.versus.judge.domain;

/**
 * One test. PUBLIC tests are shown to the player as examples; PRIVATE ones are hidden
 * and are what the verdict is actually based on.
 */
public record TestCase(Long id, Kind kind, int ordinal, String input, String expectedOutput) {

    public enum Kind {
        PUBLIC, PRIVATE
    }
}
