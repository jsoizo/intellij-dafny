package io.github.jsoizo.intellij.dafny.lexer;

import com.intellij.lexer.FlexLexer;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.TokenType;

import static io.github.jsoizo.intellij.dafny.lexer.DafnyTokenTypes.*;

// Token definitions follow dafny-lang/dafny Source/DafnyCore/Dafny.atg (CHARACTERS / TOKENS / COMMENTS).

%%

%{
  private int commentDepth;
  private int commentStart;

  private static boolean isIdChar(char c) {
    return c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '\'' || c == '?';
  }

  private IElementType endBlockComment() {
    yybegin(YYINITIAL);
    zzStartRead = commentStart;
    return BLOCK_COMMENT;
  }
%}

%public
%class _DafnyLexer
%implements FlexLexer
%unicode
%function advance
%type IElementType

%xstate IN_BLOCK_COMMENT

WHITE_SPACE = [ \t\r\n\f]+

ID_START = [A-Za-z_'?]
ID_CHAR = [A-Za-z0-9_'?]
IDENT = {ID_START} {ID_CHAR}*

DIGITS = [0-9] (_? [0-9])*
HEX_DIGIT = [0-9A-Fa-f]
HEX_DIGITS = 0x {HEX_DIGIT} (_? {HEX_DIGIT})*
EXPONENT = e -? {DIGITS}
REAL_NUMBER = {DIGITS} ( \. {DIGITS} {EXPONENT}? | {EXPONENT} )
// "2e" stays NUMBER + IDENTIFIER so that "2else" is unchanged; "2e-" would otherwise be three tokens while typing.
UNFINISHED_EXPONENT = {DIGITS} ( \. {DIGITS} )? e -

ESCAPE = \\ ( [\'\"\\0nrt] | u {HEX_DIGIT}{4} | U \{ {HEX_DIGIT} (_? {HEX_DIGIT})* \} | [^\r\n] )
// An unfinished escape is still one CHAR token: the editor relexes only two tokens back from an edit.
CHAR_ESCAPE = \\ ( u {HEX_DIGIT}{0,4} | U ( \{ [0-9A-Fa-f_]* \}? )? | [^\r\n] )?
CHAR_LITERAL = \' ( [^\'\\\r\n] \' | {CHAR_ESCAPE} \'? )
STRING_LITERAL = \" ( [^\"\\\r\n] | {ESCAPE} )* \"?
VERBATIM_STRING = @\" ( [^\"] | \"\" )* \"?

ARRAY_TYPE = "array" ( 1 [0-9] [0-9]* | [2-9] [0-9]* )? \??
BV_TYPE = "bv" ( 0 | [1-9] [0-9]* )

// Dafny.atg's Ident also accepts least, greatest, older, opaque, hide, reveal, fp32 and fp64; they stay keywords/types
// here because they are mostly used as such. Only "field" and "locals", common variable names, are left out.
KEYWORD = "abstract" | "as" | "break" | "by" | "case" | "class" | "codatatype" | "colemma" | "const"
  | "constructor" | "continue" | "copredicate" | "datatype" | "else" | "exists" | "export" | "extends"
  | "for" | "forall" | "function" | "ghost" | "greatest" | "if" | "import" | "in" | "include"
  | "inductive" | "is" | "iterator" | "label" | "least" | "lemma" | "match" | "method"
  | "modify" | "module" | "nameonly" | "new" | "newtype" | "older" | "opaque" | "opened" | "predicate"
  | "print" | "provides" | "refines" | "replaceable" | "replaces" | "return" | "returns" | "reveals"
  | "static" | "then" | "trait" | "twostate" | "type" | "var" | "while" | "yield" | "yields"

SPEC_KEYWORD = "requires" | "ensures" | "invariant" | "decreases" | "nonincreases" | "modifies" | "reads"
  | "assert" | "assume" | "expect" | "calc" | "reveal" | "hide" | "witness"
  | "old" | "fresh" | "unchanged" | "allocated" | "assigned"

BUILTIN_TYPE = "bool" | "char" | "int" | "nat" | "real" | "fp32" | "fp64" | "ORDINAL" | "object" | "object?"
  | "string" | "set" | "iset" | "multiset" | "seq" | "map" | "imap" | {ARRAY_TYPE} | {BV_TYPE}

CONSTANT = "true" | "false" | "null" | "this"

OPERATOR = "<==>" | "==>" | "<==" | "==" | "!=" | "<=" | ">=" | "&&" | "||" | "!!" | "::" | ":=" | ":|" | ":-"
  | "=>" | "-->" | "->" | "~>" | "<-" | "..." | ".." | "**" | "<<" | ">>"
  | [+\-*/%&|\^!~<>=:#@`]

%%

<YYINITIAL> {
  {WHITE_SPACE}        { return TokenType.WHITE_SPACE; }

  "//" [^\r\n]*        { return LINE_COMMENT; }
  "/*"                 { commentDepth = 1; commentStart = zzStartRead; yybegin(IN_BLOCK_COMMENT); }

  "{:" {IDENT}?        { return ATTRIBUTE; }
  // After an identifier, "@L" is a label reference such as old@L(x) or F@L(x).
  "@" {IDENT}          {
                         if (zzStartRead > 0 && isIdChar(zzBuffer.charAt(zzStartRead - 1))) {
                           yypushback(yylength() - 1);
                           return OPERATOR;
                         }
                         return ATTRIBUTE;
                       }

  // Dafny.atg scans "!in" only when a non-identifier character follows, so "!inside" is "!" + "inside".
  "!in" {ID_CHAR}*     { if (yylength() > 3) yypushback(yylength() - 1); return OPERATOR; }

  {KEYWORD}            { return KEYWORD; }
  {SPEC_KEYWORD}       { return SPEC_KEYWORD; }
  {BUILTIN_TYPE}       { return TYPE; }
  {CONSTANT}           { return CONSTANT; }

  // Must precede IDENT: "'a'" also matches IDENT with the same length, and Dafny.atg reads it as a char.
  {CHAR_LITERAL}       { return CHAR; }
  {IDENT}              { return IDENTIFIER; }

  {HEX_DIGITS}         { return NUMBER; }
  {REAL_NUMBER}        { return NUMBER; }
  {UNFINISHED_EXPONENT} { return NUMBER; }
  {DIGITS}             { return NUMBER; }

  {VERBATIM_STRING}    { return STRING; }
  {STRING_LITERAL}     { return STRING; }

  "("                  { return LPAREN; }
  ")"                  { return RPAREN; }
  "{"                  { return LBRACE; }
  "}"                  { return RBRACE; }
  "["                  { return LBRACKET; }
  "]"                  { return RBRACKET; }
  ","                  { return COMMA; }
  ";"                  { return SEMICOLON; }
  "."                  { return DOT; }

  {OPERATOR}           { return OPERATOR; }
}

// The whole nested comment is one token so that every token boundary is in YYINITIAL (restartable lexing).
<IN_BLOCK_COMMENT> {
  "/*"                 { commentDepth++; }
  "*/"                 { if (--commentDepth == 0) return endBlockComment(); }
  [^/*]+               { }
  [^]                  { }
  <<EOF>>              { return endBlockComment(); }
}

[^]                    { return TokenType.BAD_CHARACTER; }
