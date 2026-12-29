package com.pocketcode.app.data.projects

import com.pocketcode.app.designer.SwingFormModel
import com.pocketcode.app.designer.SwingJavaGenerator

/** A single file contributed by a project template. */
data class TemplateFile(val path: String, val content: String)

/**
 * A project template for "New project…".
 *
 * @param id stable template id (matches legacy language/template ids)
 * @param name human-readable template name
 * @param group display group (Web, Scripts, JVM, Compiled, Data)
 * @param desc short description shown in the template picker
 * @param main the entry/primary file path
 * @param run human-readable build/run instructions
 * @param files file path → file content (contents are the exact legacy template text)
 */
data class ProjectTemplate(
    val id: String,
    val name: String,
    val group: String,
    val desc: String,
    val main: String,
    val run: String,
    val files: Map<String, String>,
)

/**
 * Project templates ported from the legacy `src/templates.js`.
 *
 * All content is pure Kotlin data with no Android dependencies, so templates
 * can be listed, previewed and unit-tested on the JVM.
 */
object Templates {

    private val HTML_FILES = mapOf(
        "index.html" to """<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>My website</title>
  <link rel="stylesheet" href="css/style.css">
</head>
<body>
  <main class="page">
    <h1>Hello, Pocket Code!</h1>
    <p>Edit <code>index.html</code>, <code>css/style.css</code> and <code>js/script.js</code>.</p>
    <button id="greet">Click me</button>
    <p id="out" aria-live="polite"></p>
  </main>
  <script src="js/script.js"></script>
</body>
</html>
""",
        "css/style.css" to """:root {
  color-scheme: light dark;
  font-family: system-ui, -apple-system, "Segoe UI", sans-serif;
}

* {
  box-sizing: border-box;
}

body {
  margin: 0;
  min-height: 100vh;
  display: grid;
  place-items: center;
  background: #1e1f22;
  color: #dfe1e5;
}

.page {
  width: min(640px, 90vw);
  padding: 32px;
  border: 1px solid #393b40;
  border-radius: 16px;
  background: #2b2d30;
}

h1 {
  margin-top: 0;
  font-size: 2rem;
}

code {
  color: #56a8f5;
}

button {
  padding: 10px 16px;
  border: 0;
  border-radius: 8px;
  background: #548af7;
  color: #fff;
  font: inherit;
  font-weight: 600;
  cursor: pointer;
}

button:active {
  transform: translateY(1px);
}

#out {
  min-height: 1.5em;
  color: #6aab73;
}
""",
        "js/script.js" to """const button = document.querySelector('#greet');
const out = document.querySelector('#out');

button.addEventListener('click', () => {
  out.textContent = 'Your website is working!';
});
""",
    )

    private val NODE_FILES = mapOf(
        "package.json" to """{
  "name": "my-node-app",
  "version": "1.0.0",
  "private": true,
  "type": "module",
  "main": "index.js",
  "scripts": {
    "start": "node index.js"
  },
  "dependencies": {
    "express": "^4.21.2"
  }
}
""",
        "index.js" to """import express from 'express';

const app = express();
const port = process.env.PORT || 3000;

app.get('/', (req, res) => {
  res.send('<h1>Hello from Express</h1>');
});

app.listen(port, () => {
  console.log('Server running at http://localhost:' + port);
});
""",
        ".gitignore" to """node_modules/
.env
""",
    )

    private val TYPESCRIPT_FILES = mapOf(
        "package.json" to """{
  "name": "my-typescript-app",
  "version": "1.0.0",
  "private": true,
  "type": "module",
  "scripts": {
    "build": "tsc",
    "start": "node dist/index.js"
  },
  "devDependencies": {
    "@types/node": "^22.10.2",
    "typescript": "^5.7.2"
  }
}
""",
        "tsconfig.json" to """{
  "compilerOptions": {
    "target": "ES2022",
    "module": "NodeNext",
    "moduleResolution": "NodeNext",
    "outDir": "dist",
    "rootDir": "src",
    "strict": true,
    "esModuleInterop": true,
    "skipLibCheck": true
  },
  "include": ["src"]
}
""",
        "src/index.ts" to """type User = {
  name: string;
  language: string;
};

const user: User = { name: 'Pocket Code', language: 'TypeScript' };

function greet(value: User): string {
  return 'Hello, ' + value.name + '! You are writing ' + value.language + '.';
}

console.log(greet(user));
""",
        ".gitignore" to """node_modules/
dist/
""",
    )

    private val PYTHON_FILES = mapOf(
        "main.py" to """from dataclasses import dataclass


@dataclass
class Project:
    name: str
    language: str


def greet(project: Project) -> str:
    return f"Hello from {project.name}! This is {project.language}."


def main() -> None:
    project = Project(name="Pocket Code", language="Python")
    print(greet(project))


if __name__ == "__main__":
    main()
""",
        "requirements.txt" to """# Add dependencies here, one per line, then run:
# pip install -r requirements.txt
""",
    )

    private val PHP_FILES = mapOf(
        "composer.json" to """{
  "name": "example/my-project",
  "description": "A Pocket Code PHP project",
  "type": "project",
  "require": {
    "php": ">=8.2"
  }
}
""",
        "index.php" to """<?php

declare(strict_types=1);

function greet(string theName): string
{
    return "Hello, " . theName . "!";
}

echo greet("Pocket Code") . PHP_EOL;
""",
    )

    private val JAVA_FILES = mapOf(
        "pom.xml" to """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>

  <groupId>com.example</groupId>
  <artifactId>my-project</artifactId>
  <version>1.0.0</version>

  <properties>
    <maven.compiler.release>17</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
  </properties>

  <dependencies>
    <dependency>
      <groupId>org.junit.jupiter</groupId>
      <artifactId>junit-jupiter</artifactId>
      <version>5.11.3</version>
      <scope>test</scope>
    </dependency>
  </dependencies>

  <build>
    <plugins>
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-surefire-plugin</artifactId>
        <version>3.5.2</version>
      </plugin>
      <plugin>
        <groupId>org.codehaus.mojo</groupId>
        <artifactId>exec-maven-plugin</artifactId>
        <version>3.5.0</version>
        <configuration>
          <mainClass>com.example.Main</mainClass>
        </configuration>
      </plugin>
    </plugins>
  </build>
</project>
""",
        "src/main/java/com/example/Main.java" to """package com.example;

public class Main {
    public static void main(String[] args) {
        System.out.println(greet("Pocket Code"));
    }

    static String greet(String name) {
        return "Hello, " + name + "!";
    }
}
""",
        "src/test/java/com/example/MainTest.java" to """package com.example;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MainTest {
    @Test
    void greetsByName() {
        assertEquals("Hello, Pocket Code!", Main.greet("Pocket Code"));
    }
}
""",
    )

    private val SWING_FILES: Map<String, String> by lazy {
        val starter = SwingFormModel.starterSwingForm()
        mapOf(
            "Main.form.json" to SwingFormModel.serializeForm(starter),
            "Main.java" to SwingJavaGenerator.generateJava(starter),
            "README.md" to """# Java Swing GUI

A standard Java Swing window built with Pocket Code.

- `Main.form.json` is the visual form model (open with Design UI).
- `Main.java` is the generated dependency-free Java entry point.

## Run on a computer

```
javac Main.java
java Main
```
""",
        )
    }

    private val KOTLIN_FILES = mapOf(
        "settings.gradle.kts" to "rootProject.name = \"my-project\"\n",
        "build.gradle.kts" to """plugins {
    kotlin("jvm") version "2.1.0"
    application
}

group = "com.example"
version = "1.0.0"

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(kotlin("test"))
}

application {
    mainClass.set("com.example.MainKt")
}

tasks.test {
    useJUnitPlatform()
}
""",
        "src/main/kotlin/com/example/Main.kt" to """package com.example

fun greet(name: String): String = "Hello, " + name + "!"

fun main() {
    println(greet("Pocket Code"))
}
""",
    )

    private val C_MAKEFILE = "CC ?= cc\n" +
        "CFLAGS ?= -std=c11 -Wall -Wextra -O2\n" +
        "TARGET := app\n" +
        "\n" +
        ".PHONY: all clean\n" +
        "\n" +
        "all: $(TARGET)\n" +
        "\n" +
        "$(TARGET): main.c\n" +
        "\t$(CC) $(CFLAGS) main.c -o $(TARGET)\n" +
        "clean:\n" +
        "\trm -f $(TARGET)\n"

    private val C_FILES = mapOf(
        "main.c" to """#include <stdio.h>

int main(void) {
    puts("Hello, Pocket Code!");
    return 0;
}
""",
        "Makefile" to C_MAKEFILE,
    )

    private val CPP_MAKEFILE = "CXX ?= c++\n" +
        "CXXFLAGS ?= -std=c++17 -Wall -Wextra -O2\n" +
        "TARGET := app\n" +
        "\n" +
        ".PHONY: all clean\n" +
        "\n" +
        "all: $(TARGET)\n" +
        "\n" +
        "$(TARGET): main.cpp\n" +
        "\t$(CXX) $(CXXFLAGS) main.cpp -o $(TARGET)\n" +
        "clean:\n" +
        "\trm -f $(TARGET)\n"

    private val CPP_FILES = mapOf(
        "main.cpp" to """#include <iostream>
#include <string>

std::string greet(const std::string& name) {
    return "Hello, " + name + "!";
}

int main() {
    std::cout << greet("Pocket Code") << '
';
    return 0;
}
""",
        "Makefile" to CPP_MAKEFILE,
    )

    private val CSHARP_FILES = mapOf(
        "App.csproj" to """<Project Sdk="Microsoft.NET.Sdk">
  <PropertyGroup>
    <OutputType>Exe</OutputType>
    <TargetFramework>net8.0</TargetFramework>
    <ImplicitUsings>enable</ImplicitUsings>
    <Nullable>enable</Nullable>
  </PropertyGroup>
</Project>
""",
        "Program.cs" to """var name = "Pocket Code";
Console.WriteLine(Greet(name));

static string Greet(string value) => "Hello, " + value + "!";
""",
    )

    private val RUST_FILES = mapOf(
        "Cargo.toml" to """[package]
name = "my-project"
version = "0.1.0"
edition = "2021"

[dependencies]
""",
        "src/main.rs" to """fn greet(name: &str) -> String {
    format!("Hello, {name}!")
}

fn main() {
    println!("{}", greet("Pocket Code"));
}
""",
    )

    private val GO_FILES = mapOf(
        "go.mod" to """module example.com/my-project

go 1.22
""",
        "main.go" to """package main

import "fmt"

func greet(name string) string {
\treturn "Hello, " + name + "!"
}

func main() {
\tfmt.Println(greet("Pocket Code"))
}
""",
    )

    private val SQL_FILES = mapOf(
        "schema.sql" to """CREATE TABLE users (
  id INTEGER PRIMARY KEY,
  name TEXT NOT NULL,
  email TEXT UNIQUE
);

INSERT INTO users (name, email) VALUES
  ('Ada', 'ada@example.com'),
  ('Linus', 'linus@example.com');
""",
        "queries.sql" to """SELECT id, name, email
FROM users
ORDER BY name;
""",
    )

    private val MARKDOWN_FILES = mapOf(
        "notes.md" to """# Notes

## Today
- [ ] First task
- [ ] Second task

## Ideas
- 

## Links
- 
""",
    )

    private val JSON_FILES = mapOf(
        "data.json" to """{
  "app": "Pocket Code",
  "version": 1,
  "features": ["editor", "search", "projects"],
  "settings": {
    "theme": "dark",
    "fontSize": 14
  }
}
""",
    )

    private val YAML_FILES = mapOf(
        "config.yml" to """app:
  name: Pocket Code
  version: 1

editor:
  theme: dark
  fontSize: 14
  wordWrap: false

features:
  - search
  - replace
  - projects
""",
    )

    private val XML_FILES = mapOf(
        "document.xml" to """<?xml version="1.0" encoding="UTF-8"?>
<project>
  <name>Pocket Code</name>
  <language>XML</language>
  <items>
    <item id="1">Read</item>
    <item id="2">Write</item>
  </items>
</project>
""",
    )

    private val TEXT_FILES = mapOf(
        "notes.txt" to """Pocket Code notes

- 
""",
    )

    /** All templates, in legacy order. */
    val ALL: List<ProjectTemplate> = listOf(
        ProjectTemplate("html", "HTML website", "Web",
            "Responsive page with linked CSS and JavaScript", "index.html",
            """Open index.html in a browser, or serve this folder with
python3 -m http.server 8000.""", HTML_FILES),
        ProjectTemplate("node", "Node.js app", "Scripts",
            "Express server with dependencies in package.json", "index.js",
            """npm install
npm start
Then open http://localhost:3000.""", NODE_FILES),
        ProjectTemplate("typescript", "TypeScript app", "Scripts",
            "Node project with tsconfig.json and TypeScript deps", "src/index.ts",
            """npm install
npm run build
npm start""", TYPESCRIPT_FILES),
        ProjectTemplate("python", "Python app", "Scripts",
            "main.py with a requirements.txt for dependencies", "main.py",
            """python3 main.py

Install dependencies with:
pip install -r requirements.txt""", PYTHON_FILES),
        ProjectTemplate("php", "PHP app", "Scripts",
            "index.php with Composer dependencies", "index.php",
            """php index.php

Install dependencies with:
composer install""", PHP_FILES),
        ProjectTemplate("java", "Java (Maven)", "JVM",
            "pom.xml, Maven layout, JUnit test and Main.java", "src/main/java/com/example/Main.java",
            """mvn test
mvn exec:java""", JAVA_FILES),
        ProjectTemplate("swing", "Java Swing GUI", "JVM",
            "Drag-and-drop form designer with live preview and Main.java", "Main.form.json",
            """javac Main.java
java Main""", SWING_FILES),
        ProjectTemplate("kotlin", "Kotlin (Gradle)", "JVM",
            "Gradle Kotlin DSL, application plugin and Main.kt", "src/main/kotlin/com/example/Main.kt",
            """gradle test
gradle run""", KOTLIN_FILES),
        ProjectTemplate("c", "C app", "Compiled",
            "main.c with a Makefile", "main.c",
            "make\n./app", C_FILES),
        ProjectTemplate("cpp", "C++ app", "Compiled",
            "main.cpp with a Makefile", "main.cpp",
            "make\n./app", CPP_FILES),
        ProjectTemplate("csharp", "C# app", "Compiled",
            "Program.cs with a .NET project file", "Program.cs", "dotnet run", CSHARP_FILES),
        ProjectTemplate("rust", "Rust (Cargo)", "Compiled",
            "Cargo.toml and src/main.rs", "src/main.rs", "cargo run", RUST_FILES),
        ProjectTemplate("go", "Go app", "Compiled",
            "go.mod and main.go", "main.go", "go run .", GO_FILES),
        ProjectTemplate("sql", "SQL database", "Data",
            "Schema, sample rows and a query file", "schema.sql",
            """sqlite3 app.db < schema.sql
sqlite3 app.db < queries.sql""", SQL_FILES),
        ProjectTemplate("markdown", "Markdown notes", "Data",
            "A Markdown notebook with headings and checklists", "notes.md",
            "Open notes.md and start writing.", MARKDOWN_FILES),
        ProjectTemplate("json", "JSON data", "Data",
            "A sample nested JSON document", "data.json",
            "Open data.json and edit the values.", JSON_FILES),
        ProjectTemplate("yaml", "YAML config", "Data",
            "A sample application configuration", "config.yml",
            "Open config.yml and edit the values.", YAML_FILES),
        ProjectTemplate("xml", "XML document", "Data",
            "A sample XML file with nested elements", "document.xml",
            "Open document.xml and edit the elements.", XML_FILES),
        ProjectTemplate("text", "Plain text", "Data",
            "A simple notes.txt file", "notes.txt",
            "Open notes.txt and start writing.", TEXT_FILES),
    )

    private val SUGGESTED_NAMES = mapOf(
        "html" to "my-website",
        "node" to "my-node-app",
        "typescript" to "my-typescript-app",
        "python" to "my-python-app",
        "java" to "my-java-app",
        "swing" to "my-swing-app",
        "kotlin" to "my-kotlin-app",
        "c" to "my-c-app",
        "cpp" to "my-cpp-app",
        "csharp" to "my-csharp-app",
        "rust" to "my-rust-app",
        "go" to "my-go-app",
        "php" to "my-php-app",
        "sql" to "my-database",
        "markdown" to "my-notes",
        "json" to "my-data",
        "yaml" to "my-config",
        "xml" to "my-document",
        "text" to "my-notes",
    )

    /** Look up a template by id, or null if unknown. */
    fun template(id: String): ProjectTemplate? = ALL.firstOrNull { it.id == id }

    /** Suggested default project folder name for a template (legacy `suggestName`). */
    fun suggestedName(id: String): String = SUGGESTED_NAMES[id] ?: "my-project"

    /**
     * Expand a template into a file map, adding a README.md when the template
     * does not already provide one (legacy `templateFiles`).
     */
    fun filesFor(template: ProjectTemplate, projectName: String): Map<String, String> {
        val files = LinkedHashMap<String, String>()
        files.putAll(template.files)
        if (!files.containsKey("README.md")) {
            files["README.md"] =
                "# $projectName\n\n" +
                "${template.desc}.\n\n" +
                "## Build and run\n\n" +
                "${template.run}\n"
        }
        return files
    }
}
