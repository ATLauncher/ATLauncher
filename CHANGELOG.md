# Changelog

This changelog only contains the changes that are unreleased. For changes for individual releases, please visit the
[releases](https://github.com/ATLauncher/ATLauncher/releases) page on GitHub.

## 3.4.44.0

### New Features
- New Edit Instance screen for easier, better and more thorough management of instances [#556]
- Add createdAt and updatedAt times as well as totalPlayTime to instances
- Cache Forge/NeoForge processing to save on memory and time during an install, up to 58% faster [#623]
- Create launcher_log.txt to capture STDOUT/ERR messages along with some logging performance tweaks [#1011]

### Fixes
- When an instance becomes corrupt, attempt to recover it on launch [#878]
- Issue where no thumbnail url is coming through for a pack causing an error to be thrown
- Lower memory usage in a bunch of places, reducing overall memory use by up to 89% [#623]
- Cache remote images to save on processing and memory usage [#623]

### Misc
