# Factorio-Optimizer

> **For human developers.** Agent instructions live in `AGENTS.md`.

[![pipeline status](https://gitlab.com/bjrke/factorio-optimizer/badges/main/pipeline.svg)](https://gitlab.com/bjrke/factorio-optimizer/-/pipelines/latest?ref=main)

Website: <https://bjrke.gitlab.io/factorio-optimizer>

## Run locally

```shell
./gradlew run                  # CLI; options are in CliArgsParser.kt
./gradlew devServer            # web UI on http://localhost:8080
./gradlew stopDevServer        # stop the servers devServer started
./gradlew check                # formatting, detekt, JVM and browser tests
```

Predefined IntelliJ run configurations use `./gradlew jsBrowserProductionRun --continuous`
or `./gradlew jsBrowserDevelopmentRun --continuous` (humans only; agents use `devServer`).

## Generated game data

The recipe/prototype data is dumped from the Factorio data stage (`factorio --dump-data`) for
base and base + Space Age DLC, stored under `src/commonMain/resources/prototypes/`. At runtime the
web UI and CLI use the base dump, or the Space Age dump when the toggle is on.

```shell
./gradlew updateGameData   # prototypes, icons and preview sprites together
./gradlew dumpPrototypes   # needs a Linux Factorio install
./gradlew updateImages     # needs imagemagick optipng pngquant
./gradlew updateSprites    # bakes preview art into src/jsMain/resources/sprites/
```

Full prerequisites, commands and caveats: `knowledge/build.md` §Generated data.
