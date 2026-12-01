# Developer documentation

This folder is for people working on Torrenta's code. How to use Torrenta is on the website,
[torrenta-project.dev](https://torrenta-project.dev). Where a guide here and the code disagree, the
code wins, and the guide is fixed in the same change.

Start with [CONTRIBUTING.md](../CONTRIBUTING.md); coding agents start with [AGENTS.md](../AGENTS.md),
which reads the first four guides below as part of itself.

## Guides

- [architecture.md](architecture.md): the layers, where each lives, and the rules between them
- [gotchas.md](gotchas.md): what the engine, the toolkit and the platforms did, and what the code does about it
- [conventions.md](conventions.md): how code is written here, null annotations included
- [testing.md](testing.md): the build's checks, the test harness and the capture hook
- [building-and-packaging.md](building-and-packaging.md): the JDK, the build, the app image and the installers
- [release.md](release.md): cutting a release, signing, notarization and the package managers
- [decisions/](decisions/README.md): one record per choice a newcomer would question
- [ROADMAP.md](ROADMAP.md): the milestones, and where the work stands

## Formats and running

These describe a part of Torrenta in depth, for whoever builds on it; the website's guides are written
from them.

- [headless.md](headless.md): `torrenta --headless` and `torrenta-nox`, on a server, with a systemd unit
- [webapi.md](webapi.md): qBittorrent's WebUI API, for Sonarr, Radarr and remote apps
- [search-providers.md](search-providers.md): the definition files of the search providers

## Reference

- [reference/ui-redesign.md](reference/ui-redesign.md): the 2026-10-20 redesign proposal the window was built from
- [pauta-audit.md](pauta-audit.md) ([.json](pauta-audit.json)): the last audit against Pauta, the adl desktop apps guidelines
