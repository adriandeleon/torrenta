# 4. Downloads from links run curl, not an HTTP client in the JVM

## Context

Torrenta also downloads plain links (a `.iso`, a file a feed points at) beside its torrents. Doing
that well means resuming, redirects, proxies, rate limits, TLS options and odd servers; the JDK's
`HttpClient` does some of it, and every gap would be Torrenta's to fill.

## Decision

A download from a link is a `curl` process (`engine.direct`), configured on its standard input
(`curl --disable --config -`) so neither `~/.curlrc` nor a token in the link nor the proxy's password
shows in a process list. Progress is the part file's size; the total comes from the headers curl
dumps.

## Consequences

- Resuming, retries and proxies are curl's, which is better at them than anything written here.
- curl must be on the system (it is, on the three targets), and its exit codes are mapped to
  outcomes by hand (`Curl.outcome`, tested).
- curl takes a rate limit only at start, so a share of the download limit that moves restarts the
  process with `continue-at`.
