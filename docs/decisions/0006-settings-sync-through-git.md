# 6. Settings Sync goes through a git repository the person owns

## Context

Settings Sync (SET-17 to SET-20) carries the settings, the category and tag names and the search
providers between machines. A sync service of Torrenta's own would need a server, accounts and
someone to run them, and would hold every user's settings in one place.

## Decision

A round is git against a repository the person names: a private GitHub repository made from the
Sync page, or any URL git can clone. The live settings are three-way merged per key against a
base ref (`SyncMerge`, this machine winning a conflict), written over the clone, committed and
pushed; git is never asked to merge (`sync/SyncEngine`). Machine-local keys, passwords and keys
never travel (`SyncKeys`). A backup is taken before a round changes anything here (`SyncBackup`).

## Consequences

- Nothing to host, and the history of every change is the person's own, in a tool they know.
- git must be installed; without it the Sync page says so. A `gh` account is pinned per clone so
  an automatic round never prompts.
- A URL edited on one machine is a removal and an addition elsewhere, since the URL is the identity.
