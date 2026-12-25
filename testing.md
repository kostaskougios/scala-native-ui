# AIDE manual test report

Tested by hand, as a user, through the GUI only (mac-control clicks, key
presses, typing, drags, screenshots). No test scripts were written. Launched
with:

```
sbt 'aide/run /private/var/folders/.../aide-manual-2026'
```

using a fresh fixture project (`sample.txt`, `data.csv`, `config.xml`,
`subdir/nested.txt`, initialised as a git repo). `~/.aide` was restored
afterwards (`settings.yaml` back to `theme: system`, test layout removed);
the repo working tree was clean.

## What works

- **Launch with a CLI project argument** — the tree opened on that project,
  and the Git menu appeared (repo detected).
- **First launch, no saved layout** — project panels left, editor in the
  larger middle pane, Problems at the bottom.
- **File tree** — directories first, folder icons, generic file icons, an
  XML icon and a CSV icon; rows are legible on a dark surface.
- **Opening files** — double-clicking opened `sample.txt`, `data.csv` and
  `config.xml`, each in its own tab, in opening order; the window title
  follows the active file (`config.xml — AIDE`, `sample.txt — AIDE`).
- **Editing and saving** — typing works, a dirty dot appears on the tab,
  Cmd+S clears it and the change is on disk.
- **CSV highlighting** — header row in blue, data rows in white.
- **XML highlighting** — tags blue, attribute names red, attribute values
  green, comments grey/italic, text content coloured.
- **XML autocomplete** — typing `<` pops up candidates taken from the file
  itself (`settings`, `server`, `timeout`, `database`, `feature`); typing
  `ser` filtered it to `server`; clicking a candidate inserted it and
  dismissed the popup.
- **Problems panel** — breaking the XML live-reported
  `Error aide.xml config.xml:9:3: closing tag` and `:13:1: closing`; the
  errors survive a quit/relaunch.
- **Menus exist as documented** — File (New, New Window, Open File…,
  Open Project…, Close File, Save, Save As…, Close Window), Edit
  (Undo/Redo/Cut/Copy/Paste/Select All, plus the XML plugin's
  **Format ▸ Pretty-print / Re-indent** submenu), View (Themes ▸, Editor,
  File Tree, Problems), Window (New Empty Window, Split Horizontally/
  Vertically, Remove Split, list of open windows), Git (Status, Stage All,
  Commit…, Log, Push, Pull).
- **Themes** — View ▸ Themes lists System (checked), Light, Dark and the
  user theme discovered in `~/.aide/themes/` (`smoke theme`), plus
  New Theme…. Selecting Light re-skinned every window and wrote
  `theme: light` to `~/.aide/settings.yaml`.
- **Settings auto-reload** — changing the file externally from `light` to
  `dark` re-skinned the live IDE within a few seconds, no restart.
- **Git Status** — ran `git status` and showed it in the Output panel,
  correctly reporting `modified: sample.txt` (and the boot log listing all
  six plugins).
- **Right-click file tree** — context menu with New File, New Directory,
  Detach, Move to AIDE 2, Move to AIDE 3. New File created `untitled.txt`
  in the tree immediately.
- **Multi-window** — Cmd+Shift+N opened additional windows (AIDE 2,
  AIDE 3) with "No panel" / "No file open" placeholders.
- **Persistence** — Cmd+Q saved `~/.aide/window-layout.yaml` (YAML, not
  the retired `.properties` format). Relaunching restored all three
  windows, all four tabs including the dirty `config.xml`, the Problems
  entries and the project.
- **Resize (vertical divider)** — enlarging the window kept the left
  divider at its position.

## Defects found

1. **Zooming collapses the editor pane.** Clicking the green button made
   the window taller than the screen and the horizontal divider collapsed
   the editor to ~56 px (tabs only, no text, typing went nowhere). The
   collapsed value was written to `window-layout.yaml` and restored
   collapsed on relaunch. Repeated attempts to drag the divider back did
   not recover it. This contradicts the plan's claim that resizing
   preserves the divider and expands the editor pane.
2. **First double-click only selects.** The first double-click on
   `sample.txt` selected the row; only the second opened it.
3. **Autocomplete keyboard acceptance is unreliable.** With the popup
   open, Enter inserted a newline and left the typed text instead of
   accepting; Ctrl+Space produced no popup at all; the popup sometimes
   closed instead of re-filtering as more letters were typed. Mouse
   acceptance works.
4. **App menu still says "java".** Despite the code setting the submenu
   title to "AIDE", the menu bar's first item reads `java` in every
   screenshot.
5. **File menu has no Quit.** Quit lives in the `java` application menu;
   the plan lists Quit under File.

## Caveat about menu clicks

Synthetic mouse clicks on menu items consistently only *highlighted* them
(File, Edit, View, Git and context menus alike); pressing Return on the
highlighted item activated it correctly. It could not be determined
whether this is a limitation of the automation input or an app bug, so
keyboard activation was used for the rest of the session. Hovering
submenus works normally.

## What could not be tested

- **XML Format (Pretty-print / Re-indent)** — submenu verified, never
  activated on a clean document (test edits had broken the XML and the
  editor was then collapsed).
- **Autocomplete Tab acceptance** — only Enter and Ctrl+Space were
  attempted.
- **Problems-row activation** — clicking a row selected it, but it could
  not be confirmed that the caret moved to the reported offset.
- **Dragging panels/tabs between windows and tear-off** — the
  context-menu "Move to AIDE 2/3" and Detach entries were seen but not
  activated; drags of panel/tab strips were not attempted.
- **Open File… / Open Project… / Save As…** — an open panel did appear
  once by accident and rendered, but no selection was completed in any
  chooser.
- **New Theme… dialog** — menu item present; dialog, file creation and
  re-skinning not exercised.
- **Git Stage All, Commit…, Log, Push, Pull** — items present; only
  Status was run. (Push/Pull have no remote in the fixture anyway.)
- **keys.yaml rebinding and auto-reload** — no `keys.yaml` existed and
  none was created.
- **Undo/Redo/Cut/Copy/Paste/Select All** — items and shortcuts present;
  not exercised.
- **CSV edit re-highlighting, New Directory, File ▸ New, View toggles,
  Split/Remove Split, closing a dirty tab's discard prompt** — not
  exercised.
- **Non-git project** (Git menu should disappear), **corrupt/missing
  settings files**, and **the app icon** — not verified.
