package com.versus.judge0;

import java.util.List;

/** Proves the client works against a real Judge0 server. Temporary scaffolding. */
public final class Main {

    private record Case(String name, Language language, String source, String stdin, String expected) {
    }

    private static final String INPUT = "3 4";
    private static final String EXPECTED = "7";

    public static void main(String[] args) {
        Judge0Client judge0 = Judge0Client.fromEnvironment();

        System.out.println("Checking the server is up...");
        if (!judge0.isHealthy()) {
            System.err.println("Judge0 is not reachable. Is the server running, and is your "
                    + "IP still allowed in the security group?");
            System.exit(1);
        }
        System.out.println("Server is up.\n");

        List<Case> cases = List.of(
                new Case("python correct", Language.PYTHON,
                        "a, b = map(int, input().split())\nprint(a + b)", INPUT, EXPECTED),
                new Case("python wrong", Language.PYTHON,
                        "a, b = map(int, input().split())\nprint(a + b + 1)", INPUT, EXPECTED),
                new Case("python slow", Language.PYTHON,
                        "while True: pass", INPUT, EXPECTED),
                new Case("python crash", Language.PYTHON,
                        "print(1 / 0)", INPUT, EXPECTED),
                new Case("python syntax", Language.PYTHON,
                        "print(1 +", INPUT, EXPECTED),
                new Case("java correct", Language.JAVA,
                        """
                        import java.util.Scanner;
                        public class Main {
                            public static void main(String[] args) {
                                Scanner in = new Scanner(System.in);
                                System.out.println(in.nextInt() + in.nextInt());
                            }
                        }
                        """, INPUT, EXPECTED),
                new Case("java wont compile", Language.JAVA,
                        "public class Main { oops }", INPUT, EXPECTED),
                new Case("c++ correct", Language.CPP,
                        """
                        #include <iostream>
                        int main() { int a, b; std::cin >> a >> b; std::cout << a + b; }
                        """, INPUT, EXPECTED));

        System.out.printf("%-18s  %-22s %9s %10s%n", "CASE", "VERDICT", "TIME", "MEMORY");
        System.out.println("-".repeat(64));

        // A short time limit so the infinite loop does not hold us up for five seconds.
        ExecutionLimits limits = new ExecutionLimits(2.0, 5.0, 128_000);

        for (Case testCase : cases) {
            ExecutionResult result = judge0.run(
                    testCase.language(), testCase.source(), testCase.stdin(), testCase.expected(), limits);

            System.out.printf("%-18s  %-22s %8ss %8s KB%n",
                    testCase.name(),
                    result.verdict(),
                    result.timeSeconds() == null ? "-" : result.timeSeconds(),
                    result.memoryKb() == null ? "-" : result.memoryKb());

            if (!result.accepted()) {
                String why = result.failureMessage();
                if (why != null && !why.isBlank()) {
                    System.out.println("      why: " + firstLine(why));
                }
            }
        }
    }

    private static String firstLine(String text) {
        String line = text.strip().lines().findFirst().orElse("").strip();
        return line.length() > 90 ? line.substring(0, 90) + "..." : line;
    }
}
