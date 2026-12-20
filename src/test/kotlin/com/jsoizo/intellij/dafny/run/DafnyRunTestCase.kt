package com.jsoizo.intellij.dafny.run

import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.lsp.DafnySettings
import java.nio.file.Files
import java.nio.file.Path

abstract class DafnyRunTestCase : BasePlatformTestCase() {
    protected fun useDafny(path: Path) {
        val settings = DafnySettings.getInstance(project)
        val original = settings.state
        Disposer.register(testRootDisposable) { settings.loadState(original) }
        settings.update { it.copy(executablePath = path.toString()) }
    }

    internal fun configuration(): DafnyRunConfiguration =
        ConfigurationTypeUtil.findConfigurationType(DafnyRunConfigurationType::class.java).createTemplateConfiguration(project)

    protected fun tempDirectory(prefix: String): Path =
        Files.createTempDirectory(prefix).toRealPath().also { directory ->
            Disposer.register(testRootDisposable) { directory.toFile().deleteRecursively() }
            VfsRootAccess.allowRootAccess(testRootDisposable, directory.toString())
        }

    protected fun write(path: Path, content: String): Path {
        Files.createDirectories(path.parent)
        return Files.writeString(path, content)
    }

    protected fun localFile(path: Path): VirtualFile =
        requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path))

    protected fun psiFile(path: Path): PsiFile = requireNotNull(PsiManager.getInstance(project).findFile(localFile(path)))
}
