# intellij-dafny

An IntelliJ Platform plugin that adds syntax highlighting for [Dafny](https://dafny.org/) (`.dfy`) files.

The MVP covers the file type, a JFlex lexer, the syntax highlighter, and a color settings page
(Settings | Editor | Color Scheme | Dafny). There is no parser, commenter, brace matcher, or LSP support yet.

## Requirements

- JDK 21 to run Gradle
- A local IntelliJ IDEA installation to compile against. The default path is `/Applications/IntelliJ IDEA.app`;
  override it with `-PlocalIdePath=/path/to/IDE` or in `~/.gradle/gradle.properties`.

The plugin supports IntelliJ Platform 2025.3 (build 253) and later.

## Build and run

```sh
./gradlew test            # lexer tests
./gradlew buildPlugin     # plugin ZIP in build/distributions/
./gradlew verifyPlugin    # IntelliJ Plugin Verifier against 2025.3 and the local IDE
./gradlew runIde          # sandbox IDE with the plugin installed
```

In the sandbox IDE, open `src/test/testData/lexer/Sample.dfy` to check the highlighting by eye.

The lexer is generated from `src/main/grammars/Dafny.flex` by the `generateLexer` task,
which runs automatically before compilation. Its token definitions follow
[`Dafny.atg`](https://github.com/dafny-lang/dafny/blob/master/Source/DafnyCore/Dafny.atg).
