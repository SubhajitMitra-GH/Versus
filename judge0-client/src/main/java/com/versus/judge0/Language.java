package com.versus.judge0;

/**
 * Languages a player can submit in.
 *
 * <p>The number is Judge0's own id for the language — it is how we tell the server
 * which compiler to use. The full list lives at GET /languages on the server; these
 * are the ones we support in the product.
 */
public enum Language {

    PYTHON(71, "Python 3.8.1"),
    JAVA(62, "Java (OpenJDK 13.0.1)"),
    CPP(54, "C++ (GCC 9.2.0)"),
    C(50, "C (GCC 9.2.0)"),
    JAVASCRIPT(63, "JavaScript (Node.js 12.14.0)"),
    GO(60, "Go (1.13.5)");

    private final int judge0Id;
    private final String displayName;

    Language(int judge0Id, String displayName) {
        this.judge0Id = judge0Id;
        this.displayName = displayName;
    }

    public int judge0Id() {
        return judge0Id;
    }

    public String displayName() {
        return displayName;
    }
}
