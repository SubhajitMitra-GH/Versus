package com.versus.judge0;

/**
 * Resource ceilings for one run, enforced by the sandbox on the server.
 *
 * @param cpuSeconds  CPU time the program may burn before it is killed
 * @param wallSeconds real-world seconds before it is killed regardless of CPU use —
 *                    catches a program that sleeps or blocks rather than computing
 * @param memoryKb    memory ceiling; exceeding it kills the program
 */
public record ExecutionLimits(double cpuSeconds, double wallSeconds, int memoryKb) {

    /** Sensible for easy problems. Real problems should carry their own limits. */
    public static ExecutionLimits defaults() {
        return new ExecutionLimits(5.0, 10.0, 256_000);
    }
}
