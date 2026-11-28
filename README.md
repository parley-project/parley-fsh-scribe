# parley-fsh-scribe

Scribe is the full-screen text editor for [fsh](../parley-fsh)'s `edit` command. It edits a file
**where it is**, on any file system fsh is connected to (SFTP, FTP, WebDAV, JDBC, local, ...), and
saves it safely. It is an fsh plugin: one jar in a plugin folder.

```
parley:mx1> edit --list
  scribe - the full-screen editor that saves in place, with a check that the file has not changed
parley:mx1> edit --with scribe /mx1/etc/aliases
parley:mx1> alias edit='edit --with scribe'     # to make it the one edit uses
```

Without an alias `edit` uses the first editor plugin that can run, in plugin folder order, and
falls back to `$VISUAL`, `$EDITOR`, `vi` when none can (in a script or a pipe none can).

## Installing

`mvn package` copies the plugin jar to `~/.parley/fsh/plugins` (yours) as `parley-fsh-scribe.jar`; start
fsh again. (`-Dparley.fsh.plugins.skipInstall=true` turns the copy off (CI, release builds); `-Dparley.fsh.plugins.dir=DIR` copies somewhere else.) For everyone, put `target/parley-fsh-scribe-VERSION-plugin.jar` in
`/usr/local/lib/parley/fsh/plugins`. `plugins` lists it under
"editors". It needs the same parley-fsh as the one that has `EditorProvider` (it cannot be loaded by
an older one: the older fsh ignores it).

## Keys

| key | what |
|---|---|
| F2 or Ctrl-O | save |
| F10 or Ctrl-X | quit (asks about unsaved changes) |
| F3 or Ctrl-Z / F4 or Ctrl-Y | undo / redo |
| Ctrl-F | find (Enter on the same text finds the next) |
| Ctrl-G | go to line |
| Ctrl-R | replace: asks for the text and what to put, then for each match from the cursor on: yes, no, all the rest, or stop (one undo for the lot) |
| Shift with arrows, Home, End, PageUp, PageDown | select (Esc drops the selection); Ctrl-A selects all |
| Ctrl-K | cut the selection, or the line if nothing is selected |
| F5 or Ctrl-C | copy the selection, or the line |
| F6, Ctrl-U or Ctrl-V | paste (a line cut or copied with nothing selected goes above the cursor's line) |
| arrows, Home (twice: very start), End, PageUp, PageDown | move |

Typing, Backspace or Delete with a selection replaces or removes it. What is cut or copied is kept in
Scribe, not in the system clipboard (a terminal program cannot reach that).

**The terminal's own keys.** On a Unix terminal the terminal itself takes some keys before the program
sees them: Ctrl-S and Ctrl-Q (stop and start the output), Ctrl-C, Ctrl-Z and Ctrl-\\ (signals), and on some
systems Ctrl-V, Ctrl-O and Ctrl-Y. While Scribe runs it asks the terminal (`stty -isig -ixon -iexten`) to
pass them on, so the Ctrl keys are the keys the screen shows, and puts the terminal back as it was when it ends.
The function keys (F2 save, F10 quit, F3 undo, F4 redo, F5 copy, F6 paste) still work, but are not shown:
they are not the same on every system (on a Mac they are often the media keys). Where `stty` can't be run,
Ctrl-Z still undoes (Scribe takes the signal), and the others have their function keys.

## What saving does

1. The file is locked (`FileSource.tryLock`) for the moment of saving, not while you edit. If another
   process holds a lock, nothing is written and you are told.
2. Under the lock the file is compared with what was read: its time and size, and, for a file up to
   1 MiB, its content. If it differs, or was made or removed, nothing is written; you choose to
   overwrite, save under another name, reload (and lose your changes), or cancel.
3. Where the file system replaces a file in one step (`FileSourceCapabilities.atomicReplace`), the
   text goes to a hidden file next to it that is renamed over it, with the old file's permissions, so a
   failure never leaves a half-written file. Otherwise it is written in place.
4. If saving fails for any reason, your text stays on the screen and a copy is written to a file on
   this machine, whose name is shown. Closing the terminal does the same.
5. The file's line endings (LF or CRLF), its last line break (or the lack of one) and its byte order
   mark are kept as they were.

## What it will not open

A file bigger than 16 MiB (`-Dparley.fsh.scribe.maxBytes=N` changes that), one with a NUL byte, one that
is not UTF-8, a directory. It says why and `edit` does not fall back to another editor. (A bigger file
needs an editor that does not hold it all in memory; this one does.)

## Not yet

- A character that is not on the basic plane, or is wider than one column (CJK, emoji), is drawn as
  `?` / one column; editing it is correct, the screen is not.
- No mouse, no search backwards, no replace of a match that runs over a line break, no system clipboard.
- Replace works from the cursor to the end of the text, not round again.
- Only one file per run, and a name for "save as" is a name in the same folder.
- The file is read whole into memory.

## Building

`mvn package` makes `target/parley-fsh-scribe-VERSION-plugin.jar` (Lanterna included). It is built after
parley-fsh, whose `EditorProvider` it implements (`provided` scope), and uses `Tui` from
parley-files-viewer-tui-lanterna to start and end the full-screen session.
