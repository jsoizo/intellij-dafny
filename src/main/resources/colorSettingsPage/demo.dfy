/* Block comment /* nested */ */
include "lib.dfy"

module Demo {
  datatype Tree<T> = Leaf | Node(left: Tree<T>, value: T, right: Tree<T>)

  // Line comment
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
    assert m == a[0]; $
  }
}
