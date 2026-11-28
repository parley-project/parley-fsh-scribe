# Changelog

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
