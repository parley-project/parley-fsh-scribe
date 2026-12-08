# Changelog

## 2026-12-08: on parley-term, no Lanterna

- Scribe draws on parley-term's `Screen` through fsh's `FullScreen` and takes its keys from the session's terminal, so `edit` works on a browser terminal (parley-fsh-web) as well as on a console or an ssh session. `View` is built on a `FullScreen`; `Session.handle` takes a parley-term `Key` (null: the keys ended, the terminal is gone).
- Removed: Lanterna, `TtyKeys` (`stty`) and `SuspendGuard` (SIGTSTP). The terminal is in raw mode while the editor runs, so Ctrl-Z and the other Ctrl keys arrive as keys.

## 2026-11-28: the build installs the plugin

- `mvn package` copies the `-plugin` jar to `~/.parley/fsh/plugins` as `parley-fsh-scribe.jar` (the copy step is in parley-parent). `-Dparley.fsh.plugins.skipInstall=true` turns the copy off (CI, release builds); `-Dparley.fsh.plugins.dir=DIR` copies somewhere else.

## 2026-11-28: Ctrl keys, not function keys

- The key bar shows the Ctrl keys again (^O Save, ^X Quit, ^Z Undo, ^Y Redo, ^C Copy, ^U Paste), not F2, F10, F3, F4 and F5: the function keys are not the same on every system (on a Mac they are often the media keys). While Scribe runs it asks the terminal to pass Ctrl-S, Ctrl-Q, Ctrl-C, Ctrl-Z, Ctrl-Y and Ctrl-V on (`stty -isig -ixon -iexten`, after Lanterna has set the terminal up) and gives the terminal back as it was before Lanterna puts it right. The function keys still work. Where `stty` can't run, Ctrl-Z still undoes (the signal is taken) and the rest have their function keys.

## 2026-11-28: shared with parley-fsh-vi

- `Document.change(r1, c1, r2, c2, text)` is public: an editor that moves the cursor itself (parley-fsh-vi) replaces a range as one change that undo takes back. `undoPoint()` and `redoPoint()` say where the change undo or redo would take back or do again begins.
- `SuspendGuard` and its `install(Runnable)` are public, so parley-fsh-vi keeps Ctrl-Z from putting it in the background the same way Scribe does.

## 2026-11-28: Ctrl-Z

- Ctrl-Z undoes again, and no longer puts Scribe in the background. A Unix terminal turns the key into SIGTSTP, which fsh answered by stopping the running job: Scribe went on running behind the prompt and the keys went to fsh or to Scribe. While Scribe has the terminal it takes the signal and treats it as the key (undo, as F3 is); fsh's own handler is put back when Scribe ends. The same for Ctrl-Y, Ctrl-C and the others is not done: they still do not arrive (see the README).

## 2026-11-28: selection, copy and paste, replace

- Select with Shift and the move keys (Ctrl-A: all, Esc: drop); typing or deleting replaces or removes it.
- Cut (Ctrl-K), copy (Ctrl-C) and paste (Ctrl-U or Ctrl-V); with nothing selected they work on the line.
- Function keys for undo (F3), redo (F4), copy (F5) and paste (F6): Ctrl-Z, Ctrl-Y and Ctrl-C never arrive in a Unix terminal, so those keys do nothing there.
- Replace (Ctrl-R): yes, no, all the rest or stop on each match; one undo for the whole command.

## 2026-11-28: first version

- Scribe, an `EditorProvider` for fsh's `edit` (edit --with scribe): a full-screen editor on Lanterna that
  edits a file on any FileSource where it is. Saves under a lock after checking the file has not changed,
  replaces in one step where the file system can, keeps your text (and a copy on this machine) when a
  save fails, and keeps the file's line endings, final line break and byte order mark.
- Undo and redo, find, go to line, cut and paste a line, automatic indent.
- Refuses what it would damage: over 16 MiB, a NUL byte, not UTF-8, a directory.
