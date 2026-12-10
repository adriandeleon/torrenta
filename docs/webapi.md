# The Web API's contract with qBittorrent

Torrenta speaks qBittorrent's WebUI API at `/api/v2`, at the level of qBittorrent 5.0 (it says
`v5.0.0` and API `2.11`), so anything written for qBittorrent connects to it as it is. How to switch
it on, what it speaks and how to connect Sonarr or Radarr is the website's
[Remote access](https://torrenta-project.dev/docs/remote-access/) page; on a server,
[Headless](https://torrenta-project.dev/docs/headless/). The code is the `Web API` row of
[architecture.md](architecture.md). This page is how the answers are kept qBittorrent's.

## The contract and how it is kept

`QbittorrentContractTest` holds Torrenta to a real qBittorrent's answers, recorded under
`src/test/resources/com/torrenta/webapi/qbittorrent-5.1/` by `scripts/webapi/Record.java`. The
recorder plays one scenario against any server speaking the API: two `.torrent` files (one whose
data is already there, one stopped in a category with a tag) and a magnet nobody serves, then every
endpoint the website lists and the error cases clients test for. The test plays the same scenario against
Torrenta through its router and compares the shapes: every field qBittorrent writes, nothing it
does not, each the same kind of value, and the statuses and words of the answers. It runs
everywhere, with no qBittorrent installed.

To record again (a new qBittorrent, a new endpoint in the scenario), run a throwaway qBittorrent
with a profile of its own and its WebUI on, `qbittorrent-nox --profile=DIR` or the desktop build
with `QT_QPA_PLATFORM=offscreen`, copy the seeding torrent's data into its default save path, and:

```bash
java scripts/webapi/Record.java http://127.0.0.1:18090 admin PASSWORD seed.torrent pack.torrent recording/
```

Scrub the recording of the machine's paths and addresses before it goes into the test resources:
the log records the addresses qBittorrent listened on. `java scripts/webapi/Compare.java QBITTORRENT_DIR TORRENTA_DIR` compares two
recordings by shape (qBittorrent's against a live headless Torrenta's, recorded the same way), the
check behind the test's fixtures: on 2026-10-25 it found nothing between qBittorrent 5.1.0 and
Torrenta.

## The manual pass

Done on 2026-10-25 with Sonarr 4.0.20.3014 and Radarr 6.4.4.10685 (the linuxserver images, run with
podman on the host's network) against a headless Torrenta, each driven through its own API as a
person would drive its pages. What was checked:

- **Test** of the qBittorrent download client: passed in both.
- **Grab**: a release pushed to each (`release/push`, as Prowlarr hands one over) with a `.torrent`
  link served from loopback; each app fetched it and added it to Torrenta through `torrents/add`,
  multipart, with its category. The data was already in the download folder, so each finished at
  once.
- **Import**: Radarr imported *Big Buck Bunny* into its movie folder; Sonarr imported *The Expanse*
  S01E01 into `The Expanse/Season 1/`, both from `content_path`. (Sonarr first held a 6-minute file
  back as a sample: its rule wants over ten minutes for an hour-long show. A real episode passes.)
- **Remove after seeding**: with a one-minute seeding limit that stops a torrent, Torrenta stopped
  each on time and the app removed it (`torrents/delete`, with its files) half a minute later; the
  imported copies stayed. Removing a grab from Sonarr's queue removed it from Torrenta too.

A pass with a remote app on a phone is still to be written down here.
