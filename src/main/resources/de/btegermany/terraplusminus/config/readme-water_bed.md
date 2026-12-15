# Custom water bed datasets

You can add json5 files to this directory to add measured lake bed elevation datasets to
TerraPlusMinus.

Elevation dataset configurations use the same format as the datasets in the `heights` folder,
except their values are bed elevations in meters, in the same datum as the water levels. No-data
values keep the fallback carving, and beds are only used inside lake polygons defined by the
`water_bodies` configuration.

You can find the default elevation dataset configuration files
[here](https://github.com/SmylerMC/terraminusminus/blob/master/src/main/resources/net/buildtheearth/terraminusminus/dataset/scalar/heights.json5).

Your custom dataset will be loaded alongside the default ones.
In order to override them, make sure to give yours a higher priority.

Water body datasets, including measured beds, can be produced with the scripts in the plugin
repository's `tools/water` folder (see `tools/water/FORMAT.md`). For more on the dataset format,
you can refer to the [Terra++ wiki](https://github.com/BuildTheEarth/terraplusplus/wiki/Custom-terrain-dataset-guide).
