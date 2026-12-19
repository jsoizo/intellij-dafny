package com.jsoizo.intellij.dafny.run

import junit.framework.TestCase

class DafnyTestScannerTest : TestCase() {
    fun testFindsTopLevelMethodsOnlyWithExactTestAttribute() {
        val text = """
            method {:test} Top() {}
            method Helper() {}
            method {:testFoo} Almost() {}
            method {:foo} {:test} WithOtherAttribute() {}
            function {:test} FunctionTest(): int { 1 }
            lemma {:test} LemmaTest() {}
            class C {
              method {:test} ClassTest() {}
            }
            method {:testing} Testing() {}
        """.trimIndent() + "\n"

        val tests = findDafnyTests(text)

        assertEquals(listOf("Top", "WithOtherAttribute"), tests.map { it.qualifiedName })
        assertEquals(listOf("Top", "WithOtherAttribute"), tests.map { it.name })
    }

    fun testQualifiesTestsInNestedAndRepeatedModulesAndReportsOffsets() {
        val text = """
            module A {
              module Inner {
                method {:test} T() {
                  expect false;
                }
              }
              method {:test} Passing() {}
            }
            module B {
              method {:test} T() {}
            }
            method {:test} Top() {}
        """.trimIndent() + "\n"

        val tests = findDafnyTests(text)

        assertEquals(listOf("A.Inner.T", "A.Passing", "B.T", "Top"), tests.map { it.qualifiedName })
        assertEquals(listOf("T", "Passing", "T", "Top"), tests.map { it.name })
        assertEquals(
            listOf(
                text.indexOf("T()"),
                text.indexOf("Passing"),
                text.lastIndexOf("T()"),
                text.indexOf("Top"),
            ),
            tests.map { it.nameOffset },
        )
        for (test in tests) {
            assertEquals(test.name, text.substring(test.nameOffset, test.nameOffset + test.name.length))
        }
    }

    fun testHandlesModuleAttributesMultipleMethodAttributesAndCommentsOrStrings() {
        val text = """
            // method {:test} LineCommentFake() {}
            module {:foo "method {:test} StringFake() {}"} Outer {
              /* method {:test} BlockCommentFake() {} */
              module {:bar}
                Inner {
                  method {:note "expect false;"} {:test}
                  Real() {
                    var s := "method {:test} StringFake() {}";
                    var ch := '}';
                    // method {:test} AnotherCommentFake() {}
                    expect true;
                  }
                }
            }
        """.trimIndent() + "\n"

        val tests = findDafnyTests(text)

        assertEquals(listOf("Outer.Inner.Real"), tests.map { it.qualifiedName })
        assertEquals(text.indexOf("Real()"), tests.single().nameOffset)
    }

    fun testBracesInMethodBodiesAndUntestedMethodsDoNotHideLaterTests() {
        val text = """
            module M {
              method Helper() {
                var a := if true then 1 else 2;
                while (a > 0) { a := a - 1; }
              }
              method {:test} First() {
                var f := (x: int) => { x + 1 };
                expect f(1) == 2;
              }
              method {:test} Second() {}
            }
        """.trimIndent() + "\n"

        assertEquals(listOf("M.First", "M.Second"), findDafnyTests(text).map { it.qualifiedName })
    }

    fun testDottedModuleKeepsAllSegmentsAndExcludesRefinementTarget() {
        val text = """
            module A.B { method {:test} T() {} }
            module A { method {:test} T() {} }
            module C.D refines A.B { method {:test} U() {} }
        """.trimIndent()

        assertEquals(listOf("A.B.T", "A.T", "C.D.U"), findDafnyTests(text).map { it.qualifiedName })
    }

    fun testFunctionMethodSyntaxIsIgnored() {
        val text = "function method {:test} F(): int { 1 }\nmethod {:test} M() {}\n"

        assertEquals(listOf("M"), findDafnyTests(text).map { it.qualifiedName })
    }

    fun testMalformedAndIncompleteCodeDoesNotThrow() {
        val malformed = listOf(
            "",
            "method",
            "method {:test",
            "module",
            "module {",
            "method {:test} ",
            "method {:test {1}} M() {}",
            "}",
            "\"unterminated",
            "/* open comment",
            "module A { method {:test} T() {",
            "} method {:test} Outside() {}",
        )

        for (text in malformed) {
            findDafnyTests(text)
        }
        assertTrue(findDafnyTests("method {:test").isEmpty())
        assertTrue(findDafnyTests("method {:test {1}} M() {}").isEmpty())
        assertEquals(listOf("A.T"), findDafnyTests("module A { method {:test} T() {").map { it.qualifiedName })
        assertEquals(listOf("Outside"), findDafnyTests("} method {:test} Outside() {}").map { it.qualifiedName })
    }

    fun testOffsetsStayExactWithCrlfAndNonAsciiText() {
        val text = "// あ\r\nmethod {:test} T() {}\r\n"

        val test = findDafnyTests(text).single()

        assertEquals("T", test.name)
        assertEquals(text.indexOf("T()"), test.nameOffset)
        assertEquals("T", text.substring(test.nameOffset, test.nameOffset + test.name.length))
    }
}
