# Developer documentation

This folder is for people working on Torrenta's code. How to install and use Torrenta is on the
website, [torrenta-project.dev/docs](https://torrenta-project.dev/docs/), and nowhere here (Pauta
DOCS-02): running it headless, remote access and the search definition files included. Where a
guide here and the code disagree, the code wins, and the guide is fixed in the same change.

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

## The Web API

- [webapi.md](webapi.md): how the qBittorrent WebUI API is held to a real qBittorrent's answers, and the
  pass with Sonarr and Radarr. Using it is the website's
  [Remote access](https://torrenta-project.dev/docs/remote-access/) page.

## Reference

- [reference/ui-redesign.md](reference/ui-redesign.md): the 2026-10-20 redesign proposal the window was built from
- [pauta-audit.md](pauta-audit.md) ([.json](pauta-audit.json)): the last audit against Pauta, the adl desktop apps guidelines
