// Sample for lexer tests and manual checks with runIde.
/* Outer /* nested */ still a comment */
include "std/Collections.dfy"

module {:options "--function-syntax:4"} Sample refines Base {
  import opened Std.Wrappers

  datatype Option<T> = None | Some(value: T)

  trait Named {}

  class Counter extends Named, Base.Shape /* bases */ {
    var count: nat
    ghost var history: seq<int>

    constructor ()
      ensures count == 0 && history == []
    {
      count := 0;
      history := [];
    }
  }

  @IsolateAssertions
  method {:verify true} Find(a: array<int>, key: int) returns (i: int)
    requires a.Length > 0
    ensures 0 <= i ==> i < a.Length && a[i] == key
    ensures i < 0 ==> forall k :: 0 <= k < a.Length ==> a[k] != key
  {
    i := 0;
    while i < a.Length
      invariant 0 <= i <= a.Length
      decreases a.Length - i
    {
      if a[i] == key { return; }
      i := i + 1;
    }
    i := -1;
  }

  function Primes(x': nat, a?: bool, _tmp: int): (r: int)
    reads {}
  {
    if a? then x' else _tmp
  }

  method Loops(n: nat)
  {
    for i := 0 to n { print Primes (i, true, 0); }
    for i := n downto 0 { print i; }
  }

  lemma Literals(m: array2?<real>, b: bv8, c: bv0, bv02: int, array1: int)
  {
    var h := 0xFF_FF;
    var d := 1_000_000;
    var r := 3.141_59e-10 + 2e5;
    var ch := 'a';
    var nl := '\n';
    var quote := '\'';
    var rocket := '\U{1F680}';
    var s := "tab\t \"quoted\" \U{1F_680} \u0041";
    var v := @"C:\path ""quoted""
second line";
    var xs := [1, 2, 3][1..2];
    var o: object? := null;
    assert 1 !in {2} && ch !in "bc";
    assert true <==> !false;
    assume {:axiom} this == this;
    var impl := (h > 0 <== d > 0) <==> (d > 0 ==> h > 0);
  }
}
