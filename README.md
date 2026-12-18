# Factorio-Optimizer

[![pipeline status](https://gitlab.com/bjrke/factorio-optimizer/badges/main/pipeline.svg)](https://gitlab.com/bjrke/factorio-optimizer/-/pipelines/latest?ref=main)

#### Website
<https://bjrke.gitlab.io/factorio-optimizer>

#### Predefined Run Configs of Intellij:
`./gradlew jsBrowserProductionRun --continuous` or
`./gradlew jsBrowserDevelopmentRun --continuous`

#### recipes / prototypes
The recipe and prototype data is dumped from the factorio data stage with `factorio --dump-data`
for two configurations: the base game and base plus the Space Age DLC mods (`elevated-rails`,
`quality`, `recycler`, `space-age`). The resolved `data.raw` JSON is stored in
`src/commonMain/resources/prototypes/{base,space-age}.json`. Because the game resolves the whole data
stage itself, the dump already contains everything `data-updates.lua` / `data-final-fixes.lua`
change; the optimizer reads categories and recipe fields straight from it and ignores the prototype
types it does not need. Luckily there is a gradle task for it (it requires a factorio install).

`./gradlew dumpPrototypes`

To refresh the prototypes, icons and blueprint preview sprites together, run
`./gradlew updateGameData`.

At runtime the web UI and the CLI use the base dump, or the Space Age dump when the Space Age
toggle is on.

#### Updating Icons

You need a linux factorio steam installation on your system to grab some files like:
`~/.steam/steam/steamapps/common/Factorio/data/base/graphics/icons/advanced-circuit.png`

You also need some tools installed:
```shell
sudo apt install imagemagick optipng pngquant 
```

run `./gradlew updateImages` to copy and optimize new or significantly changed resource and recipe icons from all mods into the resource folder.

#### Blueprint preview sprites

The blueprint preview draws the game's own entity art. `./gradlew updateSprites` bakes it from the
raw prototype dumps (`./gradlew dumpPrototypes`, needs the Factorio install) and the entity art of
the same Steam install into `src/jsMain/resources/sprites/`: one PNG per entity and variant plus a
`catalog.json`. It needs the same `pngquant`/`optipng` tools as the icons. Any entity the bake does
not cover falls back to its icon.
