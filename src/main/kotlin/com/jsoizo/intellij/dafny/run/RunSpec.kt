package com.jsoizo.intellij.dafny.run

import kotlinx.collections.immutable.ImmutableList
import java.nio.file.Path

internal enum class DafnyOperation(val id: String, val label: String) {
    VERIFY("verify", "Verify"),
    BUILD("build", "Build"),
    RUN("run", "Run"),
    TEST("test", "Test");

    fun action(testMethod: String): RunAction =
        if (this == TEST && testMethod.isNotBlank()) RunAction.TestMethod(testMethod.trim())
        else RunAction.WholeTarget(this)

    override fun toString(): String = label

    companion object {
        fun fromId(id: String?): DafnyOperation? = entries.firstOrNull { it.id == id }
    }
}

internal sealed class RunAction(val operation: DafnyOperation) {
    class WholeTarget(operation: DafnyOperation) : RunAction(operation)
    class TestMethod(val name: String) : RunAction(DafnyOperation.TEST)
}

internal class RunSpec(
    val executable: Path,
    val target: Path,
    val action: RunAction,
    val options: ImmutableList<String>,
)

internal fun RunSpec.arguments(): List<String> = buildList {
    add(action.operation.id)
    addAll(options)
    if (action is RunAction.TestMethod) {
        add("--methods-to-test")
        add(dafnyTestMethodPattern(action.name))
    }
    add("--use-basename-for-filename=false")
    add(target.toString())
}

private val REGEX_METACHARACTERS = setOf(
    '\\', '.', '^', '$', '|', '?', '*', '+', '(', ')', '[', ']', '{', '}',
)

private fun dafnyTestMethodPattern(qualifiedName: String): String = buildString {
    append('^')
    for (c in qualifiedName) {
        if (c in REGEX_METACHARACTERS) append('\\')
        append(c)
    }
    append('$')
}
