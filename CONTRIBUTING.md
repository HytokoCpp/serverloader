# Contributing

Build and test:

```bash
./gradlew build     # compile, run tests, build the distribution
./gradlew test      # tests only, no network needed
```

JDK 21 or newer is required for the build; the Gradle wrapper downloads Gradle itself.

Tests are offline. Anything that talks to a HTTP API should be split so the parsing part can be
tested against a fixture from `src/test/resources/fixtures`. Pull requests that add behaviour
without tests are not merged.

Style: 4 spaces, no line longer than 120 characters, package layout as in `src/main/java`.
No formatter is enforced, match the surrounding code.

Commit messages: short imperative subject, body explains why if it is not obvious. Russian or
English are both fine.
