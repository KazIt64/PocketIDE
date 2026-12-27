package com.pocketcode.app.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeFormatterTest {

    private fun block(s: String): String = s.trimIndent() + "\n"

    private fun fmt(text: String, lang: String, tabWidth: Int = 2): String =
        CodeFormatter.format(text, lang, tabWidth = tabWidth)
            ?: error("Expected formatting to succeed for $lang")

    private fun assertIdempotent(text: String, lang: String, tabWidth: Int = 2) {
        val once = fmt(text, lang, tabWidth)
        val twice = fmt(once, lang, tabWidth)
        assertEquals("Formatting should be idempotent for $lang", once, twice)
    }

    @Test
    fun jsonFormatsObjectsAndArrays() {
        val input = """{"name":"pocket","tags":["a","b"],"nested":{"ok":true,"empty":{}},"emptyList":[]}"""
        val expected = block(
            """
            {
              "name": "pocket",
              "tags": [
                "a",
                "b"
              ],
              "nested": {
                "ok": true,
                "empty": {}
              },
              "emptyList": []
            }
            """,
        )
        assertEquals(expected, fmt(input, "json"))
        assertIdempotent(input, "json")
    }

    @Test
    fun jsonRespectsTabWidthAndRejectsInvalidJson() {
        assertEquals("{\n    \"a\": 1\n}\n", fmt("""{"a":1}""", "json", tabWidth = 4))
        assertNull(CodeFormatter.format("""{"a": 1,}""", "json"))
        assertNull(CodeFormatter.format("""{"a": }""", "json"))
    }

    @Test
    fun jsonPreservesEscapesAndUnicode() {
        val input = """{"quote":"say \"hi\"","path":"a\\b","emoji":"\u2728"}"""
        val expected = block(
            """
            {
              "quote": "say \"hi\"",
              "path": "a\\b",
              "emoji": "\u2728"
            }
            """,
        )
        assertEquals(expected, fmt(input, "json"))
    }

    @Test
    fun javascriptFormatsFunctionsAndSpacing() {
        val input = "function add(a,b){return a+b;}const x=[1,2,3];"
        val expected = block(
            """
            function add(a, b) {
              return a + b;
            }
            const x = [1, 2, 3];
            """,
        )
        assertEquals(expected, fmt(input, "js"))
        assertIdempotent(input, "js")
    }

    @Test
    fun javascriptPreservesStringsRegexAndTemplates() {
        val input = "const r=/a\\/b/gi;const t=`x  ${'$'}{a+1}\\n`;const s='a // not comment';"
        val expected = block(
            """
            const r = /a\/b/gi;
            const t = `x  ${'$'}{a+1}\n`;
            const s = 'a // not comment';
            """,
        )
        assertEquals(expected, fmt(input, "js"))
    }

    @Test
    fun javascriptKeepsCommentsAndObjectLiterals() {
        val input = "// lead\nconst o={a:1,b:'two'};/* tail */\nconst ok=!o.a&&o.b;"
        val expected = block(
            """
            // lead
            const o = {
              a: 1,
              b: 'two'
            };
            /* tail */
            const ok = !o.a && o.b;
            """,
        )
        assertEquals(expected, fmt(input, "js"))
    }

    @Test
    fun javascriptKeepsAsiSignificantLineBreaks() {
        val input = "function f(){return\n1}\nconst a=1\nconst b=2"
        val expected = block(
            """
            function f() {
              return
              1
            }
            const a = 1
            const b = 2
            """,
        )
        assertEquals(expected, fmt(input, "js"))
        assertIdempotent(input, "js")
    }

    @Test
    fun jsxAndTypescriptFormat() {
        val jsx = "const App=()=>{return <div className=\"x\"><span>Hello</span><b>world</b></div>;};"
        val expected = block(
            """
            const App = () => {
              return <div className="x"><span>Hello</span><b>world</b></div>;
            };
            """,
        )
        assertEquals(expected, fmt(jsx, "jsx"))
        val ts = "interface User{id:number;name:string}const u:User={id:1,name:'a'};"
        val tsExpected = block(
            """
            interface User {
              id: number;
              name: string
            }
            const u: User = {
              id: 1,
              name: 'a'
            };
            """,
        )
        assertEquals(tsExpected, fmt(ts, "ts"))
    }

    @Test
    fun javaFormatsClassAndControlFlow() {
        val input = "public class Main{public static void main(String[] args){if(args.length>0){System.out.println(\"hi\");}else{return;}}}"
        val expected = block(
            """
            public class Main {
              public static void main(String[] args) {
                if (args.length > 0) {
                  System.out.println("hi");
                } else {
                  return;
                }
              }
            }
            """,
        )
        assertEquals(expected, fmt(input, "java"))
        assertIdempotent(input, "java")
    }

    @Test
    fun kotlinFormatsAndPreservesTemplates() {
        val input = "fun main(){val x=1+2;println(\"x=\$x\")}"
        val expected = block(
            """
            fun main() {
              val x = 1 + 2;
              println("x=${'$'}x")
            }
            """,
        )
        assertEquals(expected, fmt(input, "kt"))
        assertIdempotent(input, "kt")
    }

    @Test
    fun kotlinKeepsNewlinesBetweenStatements() {
        val input = "fun f(){\nval a=1\nval b=2\nif(a<b)println(a)\n}"
        val expected = block(
            """
            fun f() {
              val a = 1
              val b = 2
              if (a < b) println(a)
            }
            """,
        )
        assertEquals(expected, fmt(input, "kt"))
    }

    @Test
    fun cAndCppKeepPreprocessorDirectives() {
        val c = "#include <stdio.h>\nint main(){printf(\"hi\");return 0;}"
        assertEquals(
            block(
                """
                #include <stdio.h>
                int main() {
                  printf("hi");
                  return 0;
                }
                """,
            ),
            fmt(c, "c"),
        )
        val cpp = "#include <vector>\nint main(){std::vector<int> v{1,2};auto x=nullptr;return 0;}"
        val cppOut = fmt(cpp, "cpp")
        assertTrue(cppOut, cppOut.contains("#include <vector>\n"))
        assertTrue(cppOut, cppOut.contains("std::vector"))
        assertIdempotent(cpp, "cpp")
    }

    @Test
    fun rustHandlesLifetimesAttributesAndMacros() {
        val input = "#[derive(Debug)]\nstruct S<'a>{name:&'a str}\nfn main(){println!(\"{}\",S{name:\"x\"}.name);}"
        val expected = block(
            """
            #[derive(Debug)]
            struct S<'a> {
              name: &'a str
            }
            fn main() {
              println!("{}", S {
                name: "x"
              }.name);
            }
            """,
        )
        assertEquals(expected, fmt(input, "rs"))
        assertIdempotent(input, "rs")
    }

    @Test
    fun csharpHandlesVerbatimAndInterpolatedStrings() {
        val input = "class C{static string P(string n){return \$\"Hi {n}\";}static string V()=>@\"a\\b\";}"
        val expected = block(
            """
            class C {
              static string P(string n) {
                return ${'$'}"Hi {n}";
              }
              static string V() => @"a\b";
            }
            """,
        )
        assertEquals(expected, fmt(input, "cs"))
    }

    @Test
    fun goKeepsLineSensitiveCompositeLiterals() {
        val input = "package main\nfunc main(){\nm:=map[string]int{\"a\":1,\"b\":2}\nfmt.Println(m)\n}"
        val expected = block(
            """
            package main
            func main() {
            m := map[string]int{"a": 1, "b": 2}
            fmt.Println(m)
            }
            """,
        )
        assertEquals(expected, fmt(input, "go"))
        assertIdempotent(input, "go")
    }

    @Test
    fun phpHandlesOpenTagsAndHeredoc() {
        val input = "<?php\nfunction f(\$x){return \$x+1;}\n"
        val expected = "<?php\nfunction f(\$x) {\n  return \$x + 1;\n}\n"
        assertEquals(expected, fmt(input, "php"))
        val heredoc = "<?php\n\$s = <<<EOT\nhello  \$name\nEOT;\necho \$s;\n"
        val heredocOut = fmt(heredoc, "php")
        assertTrue(heredocOut, heredocOut.contains("hello  \$name"))
        assertTrue(heredocOut, heredocOut.contains("EOT;"))
    }

    @Test
    fun cssFormatsRulesAtRulesAndComments() {
        val input = "/* hi */\nbody{color:red;margin:0 1px}@media (max-width:600px){" +
            ".a,.b{padding:4px;background:url(\"data:image/svg+xml;utf8,<svg></svg>\")}}"
        val expected = listOf(
            "/* hi */",
            "body {",
            "  color: red;",
            "  margin: 0 1px",
            "}",
            "@media (max-width: 600px) {",
            "  .a, .b {",
            "    padding: 4px;",
            "    background: url(\"data:image/svg+xml;utf8,<svg></svg>\")",
            "  }",
            "}",
        ).joinToString("\n") + "\n"
        assertEquals(expected, fmt(input, "css"))
        assertIdempotent(input, "css")
    }

    @Test
    fun cssPreservesFeatureQueriesPseudoClassesAndRejectsMalformed() {
        assertEquals(
            "@supports selector(a:hover) {\n  a {\n    color: red\n  }\n}\n",
            fmt("@supports selector(a:hover){a{color:red}}", "css"),
        )
        assertEquals(
            "@supports (display: grid) {\n  a {\n    color: red\n  }\n}\n",
            fmt("@supports (display:grid){a{color:red}}", "css"),
        )
        assertEquals(
            "@media (600px <= width <= 1000px) {\n  a {\n    color: red\n  }\n}\n",
            fmt("@media (600px<=width<=1000px){a{color:red}}", "css"),
        )
        assertNull(CodeFormatter.format("a{color:red", "css"))
        assertNull(CodeFormatter.format("a{color:\"x}", "css"))
        assertNull(CodeFormatter.format("/* unterminated", "css"))
    }

    @Test
    fun htmlPreservesRawContentAndOptionalClosingTags() {
        val input = "<!doctype html><html><head><title>Hi</title><style>.a{color:red}</style>" +
            "</head><body><p>Hello <b>world</b><p>Next<ul><li>one<li>two</ul>" +
            "<script>if(a<b){c()}</script></body></html>"
        val expected = block(
            """
            <!doctype html>
            <html>
              <head>
                <title>Hi</title>
                <style>.a{color:red}</style>
              </head>
              <body>
                <p>Hello <b>world</b></p>
                <p>Next</p>
                <ul>
                  <li>one</li>
                  <li>two</li>
                </ul>
                <script>if(a<b){c()}</script>
              </body>
            </html>
            """,
        )
        assertEquals(expected, fmt(input, "html"))
        assertIdempotent(input, "html")
        assertNull(CodeFormatter.format("<div", "html"))
        assertNull(CodeFormatter.format("<div><span></div>", "html"))
    }

    @Test
    fun xmlPreservesCdataCommentsAndMixedContent() {
        val input = "<?xml version=\"1.0\"?><root><!-- c --><item><![CDATA[ a\n  b ]]></item>" +
            "<mix>Hello <b>world</b> end</mix></root>"
        val expected = listOf(
            "<?xml version=\"1.0\"?>",
            "<root>",
            "  <!-- c -->",
            "  <item><![CDATA[ a",
            "  b ]]></item>",
            "  <mix>Hello <b>world</b> end</mix>",
            "</root>",
        ).joinToString("\n") + "\n"
        assertEquals(expected, fmt(input, "xml"))
        assertIdempotent(input, "xml")
        assertNull(CodeFormatter.format("<root><item></root>", "xml"))
    }

    @Test
    fun sqlFormatsQueriesCommentsAndRejectsAmbiguousSyntax() {
        val input = "-- lead\nselect a,b from users where id=1 and name='it''s' order by name desc;"
        val expected = block(
            """
            -- lead
            select a, b
            from users
            where id = 1 and name = 'it''s'
            order by name desc;
            """,
        )
        assertEquals(expected, fmt(input, "sql"))
        assertIdempotent(input, "sql")
        assertNull(CodeFormatter.format("select 'a\\'b';", "sql"))
        assertNull(CodeFormatter.format("select 1; # comment", "sql"))
        assertNull(CodeFormatter.format("DELIMITER //\nSELECT 1;", "sql"))
    }

    @Test
    fun pythonFormatsIndentationStringsAndRejectsInvalidIndentation() {
        val input = "# comment\ndef greet(name, times=2):\n    msg = f\"hi {name}\"\n" +
            "    for i in range(times):\n        print(msg, i)\n" +
            "    return {\"name\": name, \"ok\": True}\n"
        val expected = block(
            """
            # comment
            def greet(name, times=2):
              msg = f"hi {name}"
              for i in range(times):
                print(msg, i)
              return {"name": name, "ok": True}
            """,
        )
        assertEquals(expected, fmt(input, "py"))
        assertIdempotent(input, "py")
        assertEquals(
            "def f():\n    if x:\n        return 1\n",
            fmt("def f():\n  if x:\n    return 1\n", "py", tabWidth = 4),
        )
        assertEquals(
            "s = \"\"\"a\n  b\"\"\"\nx = 1  # tail\n",
            fmt("s = \"\"\"a\n  b\"\"\"\nx=1  # tail   \n", "py"),
        )
        assertEquals(
            "total = 1 + \\\n  2\n",
            fmt("total = 1 + \\\n    2\n", "py"),
        )
        assertNull(CodeFormatter.format("if x:\n  a=1\n b=2\n", "py"))
        assertNull(CodeFormatter.format("    x = 1\n    y = 2\n", "py"))
        assertNull(CodeFormatter.format("x = (1 + 2\n", "py"))
    }

    @Test
    fun markdownNormalizesListsAndPreservesCode() {
        val input = "#   Title   ##\n\n*  item\n+  other\n1)  num\n1.  num2\n---\n* * *\n" +
            "    * code bullet\n    code  \n\nKeep  \nnext\n"
        val expected = listOf(
            "# Title   ##",
            "",
            "- item",
            "- other",
            "1) num",
            "1. num2",
            "---",
            "* * *",
            "    * code bullet",
            "    code  ",
            "",
            "Keep  ",
            "next",
        ).joinToString("\n") + "\n"
        assertEquals(expected, fmt(input, "md"))
        assertIdempotent(input, "md")

        val fenced = "text\n\n```js\nconst a=1;   \n```\n\n\n<p>raw\n* not list  \n</p>\n"
        val fencedExpected = listOf(
            "text",
            "",
            "```js",
            "const a=1;   ",
            "```",
            "",
            "<p>raw",
            "* not list  ",
            "</p>",
        ).joinToString("\n") + "\n"
        assertEquals(fencedExpected, fmt(fenced, "md"))
        assertIdempotent(fenced, "md")
    }

    @Test
    fun yamlNormalizesTrailingWhitespaceAndPreservesBlockScalars() {
        val input = "# hdr  \na: 1   # note  \nb: |\n  x   \n  y\nc: >-\n  folded  \n\n  para\nd: [1, 2]   \n"
        val expected = listOf(
            "# hdr",
            "a: 1   # note",
            "b: |",
            "  x   ",
            "  y",
            "c: >-",
            "  folded  ",
            "",
            "  para",
            "d: [1, 2]",
        ).joinToString("\n") + "\n"
        assertEquals(expected, fmt(input, "yaml"))
        assertIdempotent(input, "yaml")
    }

    @Test
    fun blankAndUnsupportedInputs() {
        assertEquals("", CodeFormatter.format("", "js"))
        assertEquals("  \n", CodeFormatter.format("  \n", "json"))
        assertNull(CodeFormatter.format("const a = 1;", "txt"))
        assertNull(CodeFormatter.format("{\"a\": 1}", "form"))
        assertNull(CodeFormatter.format("const a = 1;", "unknown"))
    }

    @Test
    fun malformedInputReturnsNull() {
        assertNull(CodeFormatter.format("function f( {", "js"))
        assertNull(CodeFormatter.format("const s = 'unterminated;", "js"))
        assertNull(CodeFormatter.format("foo(1, 2", "js"))
        assertNull(CodeFormatter.format("class A {", "java"))
        assertNull(CodeFormatter.format("fun f() {", "kt"))
    }

    @Test
    fun crlfIsNormalizedAndTabWidthIsApplied() {
        val crlf = fmt("function f(){\r\nreturn 1;\r\n}\r\n", "js")
        assertTrue(crlf.none { it == '\r' })
        assertEquals("function f() {\n  return 1;\n}\n", crlf)
        assertEquals(
            "function f() {\n    return 1;\n}\n",
            fmt("function f(){return 1;}", "js", tabWidth = 4),
        )
    }

    @Test
    fun javascriptKeepsInlineImportsDestructuringAndCallArguments() {
        val input = "import React, {useState,useEffect} from 'react';export {useState as use};" +
            "const f=({x,y})=>x+y;"
        val expected = block(
            """
            import React, { useState, useEffect } from 'react';
            export { useState as use };
            const f = ({ x, y }) => x + y;
            """,
        )
        assertEquals(expected, fmt(input, "js"))
        assertIdempotent(input, "js")

        val fn = "function f({a,b}={a:1}){if(a){return a;}}const x=foo({a:1,b:2},(v)=>v);"
        val fnExpected = block(
            """
            function f({ a, b } = { a: 1 }) {
              if (a) {
                return a;
              }
            }
            const x = foo({ a: 1, b: 2 }, (v) => v);
            """,
        )
        assertEquals(fnExpected, fmt(fn, "js"))
        assertIdempotent(fn, "js")
    }

    @Test
    fun typescriptImportsAndGenericsStayIntact() {
        val input = "import type {A,B} from './t';\nexport type { A };\nconst v: Array<string> = [];"
        val expected = block(
            """
            import type { A, B } from './t';
            export type { A };
            const v: Array<string> = [];
            """,
        )
        assertEquals(expected, fmt(input, "ts"))
        assertIdempotent(input, "ts")
    }

    @Test
    fun kotlinNestedGenericsStayTight() {
        val input = "fun f(): Map<String, List<Int>> { return mapOf() }"
        val expected = block(
            """
            fun f(): Map<String, List<Int>> {
              return mapOf()
            }
            """,
        )
        assertEquals(expected, fmt(input, "kt"))
        assertIdempotent(input, "kt")
    }

    @Test
    fun rustGenericsAndLifetimesStayTight() {
        val input = "impl<'a> Foo<'a> {\nfn f<T: Clone>(x: &'a T) -> Vec<T> where T: Send {\n" +
            "vec![x.clone()]\n}\n}\nlet c = 'a';\nlet s = \"x\\\"y\";\n"
        val expected = listOf(
            "impl<'a> Foo<'a> {",
            "  fn f<T: Clone>(x: &'a T) -> Vec<T> where T: Send {",
            "    vec![x.clone()]",
            "  }",
            "}",
            "let c = 'a';",
            "let s = \"x\\\"y\";",
        ).joinToString("\n") + "\n"
        assertEquals(expected, fmt(input, "rs"))
        assertIdempotent(input, "rs")
    }
}
