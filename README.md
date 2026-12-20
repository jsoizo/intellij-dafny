# Dafny plugin for the IntelliJ Platform

Edit, verify, and run [Dafny](https://dafny.org/) code in IntelliJ-based IDEs.
This is an unofficial plugin.

- Syntax highlighting and editing for `.dfy` files
- Verification errors, method status, and inline counterexamples
- Run files and test methods; verify, build, run, or test `dfyconfig.toml` projects
- Completion, navigation, rename, formatting, and quick fixes

## Installation

1. Install the plugin from [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/37473-dafny),
   or search for **Dafny** in **Settings | Plugins | Marketplace**.
2. Install [Dafny 4](https://dafny.org/latest/Installation) and put `dafny` on your `PATH`.
3. Open a `.dfy` file. Dafny verifies it when you save it by default.

To use a different executable, set its path in **Settings | Languages & Frameworks | Dafny**.
Running programs also requires a toolchain for the target, such as the .NET SDK for the default C# target.

## Compatibility

The plugin requires IntelliJ IDEA 2026.1.4 or later and is tested only in IntelliJ IDEA.
Other IntelliJ-based IDEs with build 261.26222 or later may also work.
Language server features require the IntelliJ Platform's built-in LSP support.
Without it, highlighting and editing still work, but the server does not start.

## Verification and editing

The Dafny language server reports syntax, type, and verification errors in the editor.
A gutter icon shows each method's verification state. Click it or choose **Verify Dafny Method at Caret**
from the context menu to verify a method without saving. **Cancel Dafny Verification** stops it.
These actions target the nearest method whose name is at or above the caret; Dafny does not verify it again until the file changes.

After a verification failure, choose **Show Dafny Counterexample** to show assumptions as end-of-line inlays.
Choose **Hide Dafny Counterexample** to remove them. Editing the source or stopping the server clears the trace;
an empty response shows nothing.

The server also supplies quick documentation, **Go to Declaration**, **Find Usages**, completion, **Structure**,
**Rename**, **Reformat Code**, parameter info, and quick fixes. Edits to `dfyconfig.toml` reach the server before saving;
completion and formatting in that file remain with the IDE.

The editor supports syntax highlighting, comment actions, brace matching and closing, and spellchecking in comments.
Ghost code appears in italics. Change its style and syntax colors in **Settings | Editor | Color Scheme | Dafny**.
Most color schemes show some Dafny-specific elements as plain text.

In **Settings | Languages & Frameworks | Dafny**, you can change the verification trigger, core count, time limit,
ghost-code highlighting, and server arguments. These project settings are not shared through version control;
use `dfyconfig.toml` to share options.

If Dafny cannot start or the server stops, use the editor banner to find Dafny again, restart the server, or open settings.
The language services widget in the status bar can also restart the server and open settings.

## Run and test

To run a file with a `Main` method, choose **Run** from the editor context menu or **Current File** in the Run toolbar.
The plugin runs `dafny run` from the file's directory. Dafny verifies the program before running it.
To change the target, enter an option such as `--target js` in **Dafny options** under **Run | Edit Configurations**.

To verify, build, run, or test a project, select `dfyconfig.toml` and choose the operation from its context menu.
The command runs from the configuration file's directory, with its absolute path as the target.
Dafny reads `includes`, `excludes`, and `[options]` from that file.
You can also create a Dafny run configuration for a `.dfy` file or `dfyconfig.toml` under **Run | Edit Configurations**.

Mark a method with `{:test}` and click its gutter run icon to test it. The icon appears for top-level and module
methods, not methods in classes. To test a file or project, choose **Test** from the `.dfy` or `dfyconfig.toml` context menu.
To select a test in a run configuration, enter its qualified name in **Test method**; leave it empty to run all tests.
Use **Dafny options** to change the target or add `--no-verify` to skip verification.

A gutter test runs against the containing `.dfy` file, without the project options or tests in other files.
To use the project configuration for one test, set **Test method** in a run configuration targeting `dfyconfig.toml`.
Diagnostic and test failure locations in the Run tool window link to existing local files.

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

To install a local build, select the ZIP in `build/distributions/` using
**Settings | Plugins | Install Plugin from Disk**.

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
