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
  private int commentReturnState;

  private static boolean isIdChar(char c) {
    return c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '\'' || c == '?';
  }

  private boolean isFollowedByParen() {
    for (int i = zzMarkedPos; i < zzEndRead; i++) {
      char c = zzBuffer.charAt(i);
      if (c == '(') return true;
      if (c != ' ' && c != '\t' && c != '\r' && c != '\n' && c != '\f') return false;
    }
    return false;
  }

  private IElementType endBlockComment() {
    yybegin(commentReturnState);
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
// A declaration keyword was read: the next identifier, past whitespace, comments and attributes, is the declared name.
%xstate FUNCTION_NAME, TYPE_NAME, EXTENDS_LIST
// An attribute such as {:opaque} between a declaration keyword and the name. A nested "{...}" inside it ends it early.
%xstate FUNCTION_ATTR, TYPE_ATTR
// "@" of a label reference such as old@L(x): the label is not a function call.
%xstate LABEL_NAME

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

FUNCTION_KEYWORD = "method" | "function" | "lemma" | "predicate" | "constructor" | "iterator" | "colemma" | "copredicate"
TYPE_KEYWORD = "class" | "trait" | "datatype" | "codatatype" | "type" | "newtype"

// Dafny.atg's Ident also accepts least, greatest, older, opaque, hide, reveal, fp32, fp64 and the for-loop directions
// "to" and "downto"; they stay keywords/types here because they are mostly used as such.
// Only "field" and "locals", common variable names, are left out.
KEYWORD = "abstract" | "as" | "break" | "by" | "case" | "class" | "codatatype" | "colemma" | "const"
  | "constructor" | "continue" | "copredicate" | "datatype" | "downto" | "else" | "exists" | "export" | "extends"
  | "for" | "forall" | "function" | "ghost" | "greatest" | "if" | "import" | "in" | "include"
  | "inductive" | "is" | "iterator" | "label" | "least" | "lemma" | "match" | "method"
  | "modify" | "module" | "nameonly" | "new" | "newtype" | "older" | "opaque" | "opened" | "predicate"
  | "print" | "provides" | "refines" | "replaceable" | "replaces" | "return" | "returns" | "reveals"
  | "static" | "then" | "to" | "trait" | "twostate" | "type" | "var" | "while" | "yield" | "yields"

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

<YYINITIAL, FUNCTION_NAME, TYPE_NAME, EXTENDS_LIST, FUNCTION_ATTR, TYPE_ATTR> {
  {WHITE_SPACE}        { return TokenType.WHITE_SPACE; }

  "//" [^\r\n]*        { return LINE_COMMENT; }
  "/*"                 { commentDepth = 1; commentStart = zzStartRead; commentReturnState = yystate(); yybegin(IN_BLOCK_COMMENT); }
}

<FUNCTION_NAME> "{:" {IDENT}? { yybegin(FUNCTION_ATTR); return ATTRIBUTE_START; }
<TYPE_NAME> "{:" {IDENT}?     { yybegin(TYPE_ATTR); return ATTRIBUTE_START; }
<FUNCTION_ATTR> "}"           { yybegin(FUNCTION_NAME); return RBRACE; }
<TYPE_ATTR> "}"               { yybegin(TYPE_NAME); return RBRACE; }

<YYINITIAL> {
  "{:" {IDENT}?        { return ATTRIBUTE_START; }
  // After an identifier, "@L" is a label reference such as old@L(x) or F@L(x).
  "@" {IDENT}          {
                         if (zzStartRead > 0 && isIdChar(zzBuffer.charAt(zzStartRead - 1))) {
                           yypushback(yylength() - 1);
                           yybegin(LABEL_NAME);
                           return OPERATOR;
                         }
                         return ATTRIBUTE;
                       }

  {FUNCTION_KEYWORD}   { yybegin(FUNCTION_NAME); return KEYWORD; }
  {TYPE_KEYWORD}       { yybegin(TYPE_NAME); return KEYWORD; }
  "extends"            { yybegin(EXTENDS_LIST); return KEYWORD; }
}

// Inside an attribute, declaration keywords are plain keywords.
<YYINITIAL, FUNCTION_ATTR, TYPE_ATTR> {
  // Dafny.atg scans "!in" only when a non-identifier character follows, so "!inside" is "!" + "inside".
  "!in" {ID_CHAR}*     { if (yylength() > 3) yypushback(yylength() - 1); return OPERATOR; }

  {KEYWORD}            { return KEYWORD; }
  {SPEC_KEYWORD}       { return SPEC_KEYWORD; }
  {BUILTIN_TYPE}       { return TYPE; }
  {CONSTANT}           { return CONSTANT; }

  // Must precede IDENT: "'a'" also matches IDENT with the same length, and Dafny.atg reads it as a char.
  {CHAR_LITERAL}       { return CHAR; }
  // Generic calls such as f<int>(x) are left out: the type would depend on text arbitrarily far to the right.
  {IDENT}              { return isFollowedByParen() ? FUNCTION_CALL : IDENTIFIER; }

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

  [^]                  { return TokenType.BAD_CHARACTER; }
}

// Any other token ends the state and is scanned again in YYINITIAL.
<FUNCTION_NAME, TYPE_NAME, EXTENDS_LIST> {
  {KEYWORD} | {SPEC_KEYWORD} | {BUILTIN_TYPE} | {CONSTANT} | {CHAR_LITERAL} { yypushback(yylength()); yybegin(YYINITIAL); }
}

<FUNCTION_NAME> {IDENT} { yybegin(YYINITIAL); return FUNCTION_DECLARATION; }
<TYPE_NAME> {IDENT}     { yybegin(YYINITIAL); return TYPE_DECLARATION; }

<EXTENDS_LIST> {
  {IDENT}              { return TYPE_REFERENCE; }
  ","                  { return COMMA; }
  "."                  { return DOT; }
}

<LABEL_NAME> {IDENT}    { yybegin(YYINITIAL); return IDENTIFIER; }

<FUNCTION_NAME, TYPE_NAME, EXTENDS_LIST, LABEL_NAME> [^] { yypushback(yylength()); yybegin(YYINITIAL); }

// The whole nested comment is one token so that commentDepth never has to survive a restart between tokens.
<IN_BLOCK_COMMENT> {
  "/*"                 { commentDepth++; }
  "*/"                 { if (--commentDepth == 0) return endBlockComment(); }
  [^/*]+               { }
  [^]                  { }
  <<EOF>>              { return endBlockComment(); }
}
