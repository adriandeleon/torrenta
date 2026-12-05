# 5. The menus hide what the engine cannot do and what Simple mode puts away

## Context

KBD-04 (Pauta 6.2.0) asks that a command that cannot run is shown grayed with the reason, never
hidden, in the palette and in the menus. Torrenta has two reasons a command cannot run that last
for the whole session rather than a moment: the engine in use lacks the capability (Transmission
cannot create a torrent, rename by content layout or keep web seeds), and Simple mode, whose point
is a short list of the essentials, puts most commands away.

## Decision

The palette lists every command, a grayed one with its reason, whatever the cause. The menus
show a row that cannot run *now* (nothing selected, no file chosen, nothing to undo) grayed with
its reason as its tooltip, and pressing it says the reason in the status bar
(`MainWindow.unavailableReason`, `MenuRow.showAvailability`). The two lasting causes stay hidden
in the menus and on the toolbar: a whole menu of rows an engine can never run would be noise, and
Simple mode grayed rather than hidden would not be simple. A right-click row that cannot run is a
plain menu item, which cannot carry a tooltip; it is grayed, and the palette says why.

## Consequences

- KBD-04 is a deviation for these rows, recorded in `pauta.json`; the palette meets it whole.
- Someone looking for a missing menu row finds it in the palette, with the reason it is away.
- A new capability or a command Simple mode leaves out needs nothing more: hidden by the same rule.
