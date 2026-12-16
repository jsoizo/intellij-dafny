package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText

class DafnyToolchainTest : BasePlatformTestCase() {
    private lateinit var directory: Path

    override fun runInDispatchThread(): Boolean = false

    override fun setUp() {
        super.setUp()
        directory = createTempDirectory("dafny-toolchain").toRealPath()
    }

    override fun tearDown() {
        try {
            directory.toFile().deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    fun testConfiguredDafny4IsReady() {
        val toolchain = resolveDafnyToolchain(testDafny.toString(), candidates = emptyList())

        assertEquals(testDafny, (toolchain as DafnyToolchain.Ready).executable)
        assertEquals(4, toolchain.version.major)
    }

    fun testEmptyPathFindsDafnyOnPath() {
        val candidates = dafnyCandidates(testDafny.parent.toString(), home = directory, isWindows = false)

        val toolchain = resolveDafnyToolchain("", candidates)

        assertEquals(testDafny.parent.resolve("dafny"), (toolchain as DafnyToolchain.Ready).executable)
    }

    fun testConfiguredPathDoesNotFallBackToSearch() {
        val missing = directory.resolve("missing/dafny")

        val toolchain = resolveDafnyToolchain(missing.toString(), candidates = listOf(testDafny))

        assertEquals(missing.toString(), (toolchain as DafnyToolchain.Unusable).executable)
    }

    fun testNothingOnTheCandidatesIsNotFound() {
        val candidates = listOf(directory.resolve("dafny"), directory.resolve("bin/dafny"))

        assertEquals(DafnyToolchain.NotFound(candidates), resolveDafnyToolchain("", candidates))
    }

    fun testDafny3IsUnsupported() {
        val dafny3 = script("echo 3.13.1")

        assertEquals(
            DafnyToolchain.Unsupported(dafny3, DafnyVersion(3, 13, 1)),
            resolveDafnyToolchain(dafny3.toString(), candidates = emptyList()),
        )
    }

    fun testOutputThatIsNotAVersionIsUnusable() {
        val garbage = script("echo 'Unhandled exception'")

        val toolchain = resolveDafnyToolchain(garbage.toString(), candidates = emptyList())

        assertTrue(toolchain.toString(), (toolchain as DafnyToolchain.Unusable).reason.contains("Unhandled exception"))
    }

    fun testFailingVersionCommandIsUnusable() {
        val failing = script("exit 3")

        val toolchain = resolveDafnyToolchain(failing.toString(), candidates = emptyList())

        assertTrue(toolchain.toString(), (toolchain as DafnyToolchain.Unusable).reason.contains("code 3"))
    }

    fun testPathIsSearchedBeforeTheInstallationDirectories() {
        val home = Path.of("/home/me")

        assertEquals(
            listOf(
                Path.of("/a/dafny"),
                Path.of("/b/dafny"),
                Path.of("/opt/homebrew/bin/dafny"),
                Path.of("/usr/local/bin/dafny"),
                Path.of("/home/me/.dotnet/tools/dafny"),
            ),
            dafnyCandidates("/a::/b:/a", home, isWindows = false),
        )
    }

    fun testWindowsSearchesOnlyPath() {
        assertEquals(
            listOf(Path.of("bin", "dafny.exe"), Path.of("tools", "dafny.exe")),
            dafnyCandidates("bin;\"tools\"", Path.of("home"), isWindows = true),
        )
    }

    private fun script(body: String): Path {
        val file = directory.resolve("dafny-${System.nanoTime()}")
        file.writeText("#!/bin/sh\n$body\n")
        file.toFile().setExecutable(true)
        assertTrue(Files.isExecutable(file))
        return file
    }
}
