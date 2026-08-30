package com.versus.judge.domain;

import com.versus.judge0.Verdict;

/**
 * The answer to a submission.
 *
 * @param testsPassed how many tests passed before we stopped. When the verdict is not
 *                    ACCEPTED this is where it failed, which is useful feedback on its
 *                    own — "passed 7 of 12" tells a player far more than "wrong answer"
 * @param testsTotal  how many we intended to run
 * @param judgedInMs  wall-clock wait for the player, dominated by Judge0's per-test
 *                    sandbox overhead rather than by their code
 */
public record SubmissionResult(
        Long submissionId,
        String problemSlug,
        Verdict verdict,
        int testsPassed,
        int testsTotal,
        Integer maxRuntimeMs,
        Integer maxMemoryKb,
        String failureMessage,
        long judgedInMs) {

    public boolean accepted() {
        return verdict == Verdict.ACCEPTED;
    }
}
