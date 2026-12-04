# 7. Remote access speaks qBittorrent's WebUI API

## Context

Sonarr, Radarr, Prowlarr and the phone apps people already use drive a torrent client over HTTP.
An API of Torrenta's own would reach none of them until each added support for it.

## Decision

Remote access is qBittorrent's WebUI API at `/api/v2`, answered word for word: the same paths,
fields, kinds and statuses, its quirks kept (`QbittorrentContractTest` holds Torrenta's answers to
qBittorrent 5.1.0's recorded ones). The doors are Torrenta's: a `Host` check against DNS
rebinding, an `Origin` check, PBKDF2 passwords, a ban after five failed logins, and every path a
client names kept inside the allowed folders.

## Consequences

- The *arr apps and qBittorrent's alternative web UIs work unchanged.
- A field qBittorrent adds in a new version is ours to add; the contract test says what changed.
- Torrenta's own features with no qBittorrent counterpart (links through curl, updatable
  torrents) are not reachable over the API.
