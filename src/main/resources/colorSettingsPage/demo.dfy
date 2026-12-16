/* Block comment /* nested */ */
include "lib.dfy"

module Demo {
  datatype Tree<T> = Leaf | Node(left: Tree<T>, value: T, right: Tree<T>)

  trait Shape {}
  class Square extends Shape {}

  function Size<T>(t: Tree<T>): nat {
    if t.Leaf? then 0 else Size(t.left) + 1 + Size(t.right)
  }

  // Line comment
  @IsolateAssertions
  method {:verify true} Max(a: array<int>, x': nat) returns (m: int)
    requires a.Length > 0 && x' < a.Length
    ensures forall i :: 0 <= i < a.Length ==> a[i] <= m
  {
    var b: bv8 := 0xff as bv8;
    var r: real := 1_000.5e-3;
    var c: char := '\n';
    var s: string := "tab\t" + @"verbatim ""quote""";
    var ok := c !in s && this != null && true;
    m := a[0];
    <ghost>ghost var first := m;</ghost>
    for i := 1 to a.Length { m := if a[i] > m then a[i] else m; }
    assert m >= a[0]; $
  }
}
