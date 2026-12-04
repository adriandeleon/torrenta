# 9. Deluge's state is read from its pickle as data, never unpickled

## Context

Importing from Deluge needs `torrents.state`, a Python pickle. Unpickling runs whatever the file
names, which is how a crafted pickle runs code; and there is no Python inside Torrenta anyway.

## Decision

`migrate.Pickle` reads protocols 0 to 5 as a stream of opcodes into plain values: a class is a
`Global` name, an object an `Obj` of its type and state, and a call is never made. Lengths are
checked before anything is allocated. The importer then reads the fields it needs by name.

## Consequences

- A hostile state file can at worst fail to import; it cannot run anything.
- A Deluge version that changes its classes' state needs the reader taught the new names.
