# intellij-dafny

An IntelliJ Platform plugin that adds syntax highlighting for [Dafny](https://dafny.org/) (`.dfy`) files.

The plugin covers:

- the file type and a JFlex lexer
- the syntax highlighter and a color settings page (Settings | Editor | Color Scheme | Dafny)
- a flat PSI tree, in which every token sits directly under the file, so comments are real comments
- Comment with Line Comment (`//`) and Comment with Block Comment (`/* */`)
- brace matching for `()`, `[]`, `{}` and attributes such as `{:axiom}`
- spellchecking of comments only, so keywords and identifiers are not flagged

There is no grammar, formatter, or LSP support yet.

## Requirements

- JDK 21 to run Gradle

The plugin supports IntelliJ Platform 2025.3 (build 253) and later. It is compiled and tested against
IntelliJ IDEA 2025.3, which Gradle downloads on the first build.

`runIdeLocal` and the local-IDE check of `verifyPlugin` use a local IntelliJ IDEA installation when it exists. The default path is
`/Applications/IntelliJ IDEA.app`; override it with `-PlocalIdePath=/path/to/IDE` or in `~/.gradle/gradle.properties`.

## Build and run

```sh
./gradlew test            # lexer and editor tests
./gradlew buildPlugin     # plugin ZIP in build/distributions/
./gradlew verifyPlugin    # IntelliJ Plugin Verifier against 2025.3 and the local IDE
./gradlew runIde          # sandbox IntelliJ IDEA 2025.3 with the plugin installed
./gradlew runIdeLocal     # the same, with the local IDE
```

In the sandbox IDE, open `src/test/testData/lexer/Sample.dfy` to check the highlighting by eye.

The lexer is generated from `src/main/grammars/Dafny.flex` by the `generateLexer` task,
which runs automatically before compilation. Its token definitions follow
[`Dafny.atg`](https://github.com/dafny-lang/dafny/blob/master/Source/DafnyCore/Dafny.atg).

## Dependency versions

Versions live in [`gradle/libs.versions.toml`](gradle/libs.versions.toml), and Gradle dependency locking pins
every resolved version in the `*.lockfile` files. After changing a version, update the lock state and commit it:

```sh
./gradlew dependencies buildEnvironment --write-locks
```

Configurations that resolve the local IDE are not locked, because the local IDE differs per machine.
