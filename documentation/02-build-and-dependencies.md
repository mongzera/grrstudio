# Build and Dependencies

## Requirements

- Java 21 (`maven.compiler.source` / `target` are set to 21).
- Maven (the repository does not include a Maven wrapper).

## Maven dependencies

| Group | Artifact | Version | Purpose |
| --- | --- | --- | --- |
| `com.fifesoft` | `rsyntaxtextarea` | 4.0.1 | Code editor component, theming, syntax styles |
| `com.formdev` | `flatlaf` | 3.8 | FlatDarcula look and feel |
| `com.fazecast` | `jSerialComm` | 2.11.4 | Serial port access for device detection, UART, and upload |
| `com.mongzera` | `grrasm` | 1.0.0 (system scope) | Local assembler jar at `lib/grrasm.jar` |
| `org.junit.jupiter` | `junit-jupiter` | 5.13.4 (test scope) | Unit and integration tests |

The assembler is declared with `<scope>system</scope>` and
`<systemPath>${project.basedir}/lib/grrasm.jar</systemPath>`. It is invoked as
a process, not imported as a library, so the jar must exist at runtime. The
path can be overridden with `-Dgrrasm.jar=/path/to/grrasm.jar`.

Because the assembler uses system scope, Maven packaging plugins will not bundle
it into a produced artifact by default. There is currently no shade/exec plugin
configuration.

## Runtime files

- `lib/grrasm.jar` — standalone assembler CLI used by **Build**.
- `pythonutils/upload_grr.py` — reference implementation of the upload
  protocol. The application does not execute it; the Java uploader replaces it.

## Building

```sh
mvn compile
```

To run during development, launch `com.mongzera.grrstudio.Main` from the IDE or
add an `exec-maven-plugin`/run configuration. The working directory should be
the project root so `lib/grrasm.jar` and `pythonutils/` resolve; the code also
falls back to paths relative to `target/classes` when launched there.

## Tests

JUnit 5 tests live under `src/test/java`. The compiler tests compile GRR-TS
sources in memory and assert on generated data sections, emitted `H_ALLOC` /
`H_FREE` instructions, and diagnostics; one integration test assembles generated
array code with `lib/grrasm.jar` when the jar is present.

```sh
mvn test
```

The Surefire plugin is pinned to 3.5.4 in `pom.xml` so the JUnit Platform is used.
