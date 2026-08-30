package com.versus.judge0;

/**
 * What came back from one run.
 *
 * @param verdict        what the player sees
 * @param stdout         what the program printed
 * @param stderr         the crash message, if it crashed
 * @param compileOutput  the compiler's complaint, if it did not compile
 * @param timeSeconds    CPU seconds used; null if it never ran
 * @param memoryKb       peak memory; null if it never ran
 * @param judge0Status   Judge0's own wording, e.g. "Runtime Error (SIGSEGV)". Kept for
 *                       debugging — the six crash types collapse into RUNTIME_ERROR above
 */
public record ExecutionResult(
        Verdict verdict,
        String stdout,
        String stderr,
        String compileOutput,
        Double timeSeconds,
        Integer memoryKb,
        String judge0Status) {

    public boolean accepted() {
        return verdict == Verdict.ACCEPTED;
    }

    /** The most useful message to show a player who did not get ACCEPTED. */
    public String failureMessage() {
        if (compileOutput != null && !compileOutput.isBlank()) {
            return compileOutput.strip();
        }
        if (stderr != null && !stderr.isBlank()) {
            return stderr.strip();
        }
        return judge0Status;
    }
}
