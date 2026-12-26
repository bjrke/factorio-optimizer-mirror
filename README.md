# Factorio-Optimizer

> **For human developers.** Agent instructions live in `AGENTS.md`.

[![pipeline status](https://gitlab.com/bjrke/factorio-optimizer/badges/main/pipeline.svg)](https://gitlab.com/bjrke/factorio-optimizer/-/pipelines/latest?ref=main)

#### Website
<https://bjrke.gitlab.io/factorio-optimizer>

#### Predefined Run Configs of IntelliJ:
`./gradlew jsBrowserProductionRun --continuous` or
`./gradlew jsBrowserDevelopmentRun --continuous`

#### recipes / prototypes
The recipe and prototype data is dumped from the Factorio data stage with
`factorio --dump-data` for the base game and base + Space Age DLC. The resolved
`data.raw` JSON is stored in `src/commonMain/resources/prototypes/{base,space-age}.json`.

```shell
./gradlew dumpPrototypes   # needs a Factorio install
./gradlew updateGameData   # refreshes prototypes, icons and sprites together
```

At runtime the web UI and the CLI use the base dump, or the Space Age dump when
the Space Age toggle is on.

#### Updating Icons

You need a Linux Factorio Steam installation and `imagemagick optipng pngquant`:

```shell
sudo apt install imagemagick optipng pngquant
./gradlew updateImages
```

#### Blueprint preview sprites

`./gradlew updateSprites` bakes the game's entity art into
`src/jsMain/resources/sprites/` (one PNG per entity/variant plus `catalog.json`).
Entities the bake does not cover fall back to their icon.

Full details and caveats: `knowledge/build.md` §Generated data.
