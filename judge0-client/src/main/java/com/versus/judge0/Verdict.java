package com.versus.judge0;

/**
 * The result a player sees.
 *
 * <p>Judge0 reports 14 different statuses, six of which are just different flavours of
 * "your program crashed" (segfault, divide by zero, abort, non-zero exit...). Players do
 * not care which signal killed it, so we collapse those into one RUNTIME_ERROR and keep
 * the detail in {@link ExecutionResult#stderr()} for anyone who wants it.
 */
public enum Verdict {

    ACCEPTED,
    WRONG_ANSWER,
    TIME_LIMIT_EXCEEDED,
    COMPILATION_ERROR,
    RUNTIME_ERROR,

    /** Judge0 itself failed. Never the player's fault — do not penalise them for it. */
    INTERNAL_ERROR;

    /** Maps a Judge0 status id (see GET /statuses) onto our smaller set. */
    static Verdict fromJudge0StatusId(int statusId) {
        return switch (statusId) {
            case 3 -> ACCEPTED;
            case 4 -> WRONG_ANSWER;
            case 5 -> TIME_LIMIT_EXCEEDED;
            case 6 -> COMPILATION_ERROR;
            case 7, 8, 9, 10, 11, 12 -> RUNTIME_ERROR;
            default -> INTERNAL_ERROR;   // 1, 2 (still running), 13, 14
        };
    }
}
