"use client";

import { useMemo } from "react";
import CodeMirror from "@uiw/react-codemirror";
import { python } from "@codemirror/lang-python";
import { java } from "@codemirror/lang-java";
import { cpp } from "@codemirror/lang-cpp";
import type { Language } from "@/lib/useDuel";

/**
 * The editor is bought, not built: CodeMirror 6 handles syntax, brackets,
 * indentation and selection, and no part of that is our product. It wears the
 * cabinet's colours via .cm-* overrides in globals.css.
 */

export const STARTERS: Record<Language, string> = {
  PYTHON: `import sys

def main():
    data = sys.stdin.read().split()
    # your solution here
    print()

main()
`,
  JAVA: `import java.util.*;
import java.io.*;

public class Main {
    public static void main(String[] args) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        // your solution here
    }
}
`,
  CPP: `#include <bits/stdc++.h>
using namespace std;

int main() {
    ios::sync_with_stdio(false);
    cin.tie(nullptr);
    // your solution here
    return 0;
}
`,
};

export const LANGUAGES: { id: Language; label: string }[] = [
  { id: "PYTHON", label: "Python" },
  { id: "JAVA", label: "Java" },
  { id: "CPP", label: "C++" },
];

export default function CodePane({
  language,
  value,
  onChange,
  disabled,
}: {
  language: Language;
  value: string;
  onChange: (v: string) => void;
  disabled?: boolean;
}) {
  const extensions = useMemo(() => {
    switch (language) {
      case "PYTHON":
        return [python()];
      case "JAVA":
        return [java()];
      case "CPP":
        return [cpp()];
    }
  }, [language]);

  return (
    <div className="h-full min-h-0 overflow-hidden">
      <CodeMirror
        value={value}
        onChange={onChange}
        extensions={extensions}
        editable={!disabled}
        height="100%"
        basicSetup={{
          lineNumbers: true,
          highlightActiveLine: true,
          bracketMatching: true,
          closeBrackets: true,
          autocompletion: false,
          foldGutter: false,
          // The duel's own shortcut owns Mod-Enter; CodeMirror must not eat it.
          defaultKeymap: true,
        }}
        className="h-full"
      />
    </div>
  );
}
