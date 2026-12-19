package com.jsoizo.intellij.dafny.lsp

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText

class DafnyToolchainTest : BasePlatformTestCase() {
    private val directory: Path by lazy { createTempDirectory("dafny-toolchain").toRealPath() }

    override fun runInDispatchThread(): Boolean = false

    override fun tearDown() {
        try {
            directory.toFile().deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    fun testConfiguredDafny4IsReady() {
        val toolchain = resolveDafnyToolchain(testDafny.toString())

        assertEquals(testDafny, (toolchain as DafnyToolchain.Ready).executable)
        assertEquals(4, toolchain.version.major)
    }

    fun testEmptyPathFindsDafny4OnPath() {
        val toolchain = resolveDafnyToolchain("")

        assertEquals(4, (toolchain as DafnyToolchain.Ready).version.major)
    }

    fun testMissingConfiguredPathIsUnusable() {
        val missing = directory.resolve("missing/dafny")

        assertEquals(DafnyToolchain.Unusable(missing), resolveDafnyToolchain(missing.toString()))
    }

    fun testDafny3IsUnsupported() {
        val dafny3 = script("echo 3.13.1")

        assertEquals(DafnyToolchain.Unsupported(dafny3, DafnyVersion(3, 13, 1)), resolveDafnyToolchain(dafny3.toString()))
    }

    fun testInvalidOrFailedVersionCommandIsUnusable() {
        for (body in listOf("echo 'Unhandled exception'", "echo 4.999999999999.0", "echo 4.11.0; exit 3")) {
            val executable = script(body)
            assertEquals(body, DafnyToolchain.Unusable(executable), resolveDafnyToolchain(executable.toString()))
        }
    }

    private fun script(body: String): Path {
        val file = directory.resolve("dafny-${System.nanoTime()}")
        file.writeText("#!/bin/sh\n$body\n")
        file.toFile().setExecutable(true)
        assertTrue(Files.isExecutable(file))
        return file
    }
}
