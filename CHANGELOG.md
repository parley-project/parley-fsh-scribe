# Changelog

## 2026-11-28: first version

- Scribe, an `EditorProvider` for fsh's `edit` (edit --with scribe): a full-screen editor on Lanterna that
  edits a file on any FileSource where it is. Saves under a lock after checking the file has not changed,
  replaces in one step where the file system can, keeps your text (and a copy on this machine) when a
  save fails, and keeps the file's line endings, final line break and byte order mark.
- Undo and redo, find, go to line, cut and paste a line, automatic indent.
- Refuses what it would damage: over 16 MiB, a NUL byte, not UTF-8, a directory.
