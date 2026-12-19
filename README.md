# Dafny plugin for the IntelliJ Platform

This plugin adds editor support for [Dafny](https://dafny.org/) source files (`.dfy`).
It highlights and edits Dafny code on its own, and connects to the Dafny language server for errors, verification, and navigation.

## Features

- Syntax highlighting for keywords, constants such as `true` and `null`, numbers, strings, characters, comments,
  and attributes.
  Specification keywords such as `requires` and `ensures` use the keyword color by default.
  A nested block comment is colored as one comment, and a verbatim string (`@"..."`) can span several lines.
- Names after `method`, `function`, `lemma`, `predicate`, and similar keywords use the IDE's function declaration color.
- Built-in types, operators, names after `class`, `datatype`, and similar keywords, types after `extends`,
  and names followed by `(` have their own color settings.
  Most color schemes show them as plain text. Darcula colors built-in types and types after `extends`.
  To change these colors, open **Settings | Editor | Color Scheme | Dafny**.
- **Comment with Line Comment** (`//`) and **Comment with Block Comment** (`/* */`).
- Brace matching and automatic closing for `()`, `[]`, `{}`, and attributes such as `{:axiom}`.
- Spellchecking in comments only. Strings, keywords, and identifiers are not checked.

### Running Dafny programs

Open a `.dfy` file with a `Main` method and choose **Run** from the editor context menu or choose **Current File** in the Run toolbar.
The plugin runs `dafny run` from the directory containing the file and shows the output in the Run tool window.
Dafny verifies the program before running it. Install the toolchain for your target, such as the .NET SDK for the default C# target.
To change the target, open **Run | Edit Configurations** and enter an option such as `--target js` in **Dafny options**.

To verify, build, run, or test a Dafny project, open or select `dfyconfig.toml` and choose **Verify**, **Build**, **Run**, or **Test** from its context menu.
Each command runs `dafny verify`, `dafny build`, `dafny run`, or `dafny test` from the directory containing `dfyconfig.toml`, with the absolute path to that file as the target.
Dafny reads `includes`, `excludes`, and `[options]` from `dfyconfig.toml`.
You can also add a Dafny run configuration in **Run | Edit Configurations**, select its operation, and enter a `.dfy` file or a file named exactly `dfyconfig.toml` in **Dafny file**.
The `.dfy` editor context menu creates a **Run** configuration for that file, and also a **Test** configuration when the file contains tests.

In the Run tool window, click a diagnostic location such as `src/Related.dfy(3,0)` to open the source at that position.
Errors, warnings, info messages, and related locations can link to existing local files.
Test runs also link failing expectation locations and the halted test location.
Relative paths resolve from the command's working directory.
The plugin passes `--use-basename-for-filename=false` so Dafny includes the path needed to resolve files in subdirectories.

### Running Dafny tests

Mark a method with `{:test}` and click the run icon in the gutter next to its name to run that method.
The icon appears on top-level and module test methods in a `.dfy` file. Methods in classes are not included.
To run all tests in a `.dfy` file, use its generated **Test** configuration from the editor context menu or the Run toolbar.
To run all tests in a project, open or select `dfyconfig.toml` and choose **Test** from its context menu.
You can also add a Dafny run configuration, select the **Test** operation, and enter a qualified method name in **Test method**; leave it empty to run all tests.
Dafny compiles and runs tests with its default target; enter an option such as `--target java` in **Dafny options** to pick another target, or add `--no-verify` to skip verification.

A gutter run targets the containing `.dfy` file, not the `dfyconfig.toml` project.
Tests in other files of the project and project options are not included in that run.
To run one method with the project configuration, set **Test method** on a run configuration whose Dafny file is `dfyconfig.toml`.

### Language server

When you open a `.dfy` file, the plugin starts the Dafny language server (`dafny server`) and shows what it reports:

- Syntax, type, and verification errors in the editor.
  By default, Dafny verifies a file when you save it, not when you open or edit it.
- An icon in the gutter next to each method name shows its verification state: not verified since the last change,
  waiting, verifying, failed, or verified.
- To verify one method without saving, click its gutter icon, or right-click in the method and choose
  **Verify Dafny Method at Caret**. **Cancel Dafny Verification** in the same menu stops it.
  Both menu items act on the nearest method whose name is at or above the caret.
  Dafny does not verify a method again until you change the file.
- After a verification failure, right-click and choose **Show Dafny Counterexample** to request and display Dafny's
  assumptions as end-of-line inlays. Choose **Hide Dafny Counterexample** to remove them.
  Editing the source or stopping the language server clears the displayed trace; an empty response shows nothing.
- Ghost code, which Dafny uses only for verification and does not compile, is shown in italics
  and keeps its syntax colors. To change its style, open **Settings | Editor | Color Scheme | Dafny**.
- Quick documentation on hover, **Go to Declaration**, **Find Usages**, code completion, the **Structure** view,
  **Rename**, **Reformat Code**, parameter info, and quick fixes.
- Edits to `dfyconfig.toml` reach the server before you save them.
  Completion and formatting in `dfyconfig.toml` stay with the IDE.

The plugin needs Dafny 4. It uses the first `dafny` it finds on `PATH`.
To use another Dafny, set its path in **Settings | Languages & Frameworks | Dafny**.
The same page sets when Dafny verifies (on save, on change, or never), the number of cores, the verification time limit,
whether to highlight ghost code, and extra arguments for `dafny server`.
These settings belong to the project and are not shared through version control.
To share options with your team, put them in `dfyconfig.toml`.

If Dafny is missing, is not version 4, or cannot run, or if the server stops unexpectedly, a banner at the top of the editor
says so. The banner can look for Dafny again or restart the server, and it links to the settings.
The language services widget in the status bar can also restart the server and open the settings.

## Compatibility

The plugin requires IntelliJ IDEA 2026.1.4 or later.
It is tested only in IntelliJ IDEA.
It depends only on the IntelliJ Platform, so other IntelliJ-based IDEs should also work if their build is 261.26222 or later (see **Help | About**).
The language server features use the IntelliJ Platform's built-in LSP support.
In an IDE without it, highlighting and editing still work, but the plugin does not start the server.

## Installation

To install a build from this repository, use **Install Plugin from Disk**.

1. Clone this repository, and then run `./gradlew buildPlugin` with JDK 21.
   The ZIP is `build/distributions/intellij-dafny-<version>.zip`.
2. In the IDE, open **Settings | Plugins**.
3. Click the gear icon, and then click **Install Plugin from Disk**.
4. Select the ZIP file.

## Issues

Report bugs and feature requests in [GitHub Issues](https://github.com/jsoizo/intellij-dafny/issues).

## Development

You need JDK 21 to run Gradle.
Gradle downloads IntelliJ IDEA 2026.1.4 on the first build and compiles and tests the plugin against it.

Put Dafny 4 on `PATH` before running the tests. One test checks how the plugin finds Dafny there.
Set `DAFNY_EXECUTABLE` to override the executable used by the test fixtures.

### Build and run

```sh
./gradlew test            # lexer, editor, and language server tests
./gradlew buildPlugin     # plugin ZIP in build/distributions/
./gradlew verifyPlugin    # Plugin Verifier against 2026.1.4 and the local IDE
./gradlew runIde          # sandbox IntelliJ IDEA 2026.1.4 with the plugin installed
./gradlew runIdeLocal     # sandbox of the local IDE (only if Gradle finds one)
```

To check the highlighting by eye, open `src/test/testData/lexer/Sample.dfy` in the sandbox IDE.

The sandbox IDE cannot reload this plugin, and a second `runIde` hands its work to the sandbox IDE that is already running.
Close the sandbox IDE before you run `runIde` again.

`runIdeLocal` exists only when Gradle finds a local IntelliJ IDEA installation.
Without one, `verifyPlugin` checks only against 2026.1.4.
The local IDE must be 2026.1.4 or later, or it does not load the plugin.
The default path is `/Applications/IntelliJ IDEA.app`.
To use another path, pass `-PlocalIdePath=/path/to/IDE` or set `localIdePath` in `~/.gradle/gradle.properties`.

### Lexer and parser

The `generateLexer` task generates the lexer from `src/main/grammars/Dafny.flex` before compilation.
The token definitions follow [`Dafny.atg`](https://github.com/dafny-lang/dafny/blob/master/Source/DafnyCore/Dafny.atg).

After each edit, the editor re-lexes the file from at least two tokens before the edited token.
So a token's type can depend only on the lexer state and on the next two tokens.
`DafnyIncrementalHighlightingTest` edits code one character at a time and checks that the editor's tokens match a full lex.

The parser is flat. Every token sits directly under the file.
The parser exists so that comments become PSI comments, which the spellchecker needs.

### Dependency versions

Versions are in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).
Gradle dependency locking pins resolved versions in the `*.lockfile` files.
Configurations that resolve the local IDE are not locked, because the local IDE differs on each machine.
After you change a version, update the lock state and commit the lock files:

```sh
./gradlew dependencies buildEnvironment --write-locks
```

## License

[MIT](LICENSE)
