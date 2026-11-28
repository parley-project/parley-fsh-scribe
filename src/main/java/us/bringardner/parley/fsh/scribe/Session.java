/**
 * <PRE>
 *
 * Copyright Tony Bringardner 2026 <A href="http://bringardner.com/tony">Tony Bringardner</A>
 *
 *   Licensed under the Apache License, Version 2.0 (the "License");
 *   you may not use this file except in compliance with the License.
 *   You may obtain a copy of the License at
 *
 *       <A href="http://www.apache.org/licenses/LICENSE-2.0">http://www.apache.org/licenses/LICENSE-2.0</A>
 *
 *   Unless required by applicable law or agreed to in writing, software
 *   distributed under the License is distributed on an "AS IS" BASIS,
 *   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *   See the License for the specific language governing permissions and
 *   limitations under the License.
 *  </PRE>
 *
 *	@author Tony Bringardner
 */
package us.bringardner.parley.fsh.scribe;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;

import us.bringardner.parley.files.FileSource;

/**
 * One editing session on one file: the keys, and what they do. It draws nothing (see {@link View})
 * and asks through a {@link Prompter}, so it can be run without a screen.
 *
 * <pre>
 * F2 or Ctrl-O save    F10 or Ctrl-X quit    Ctrl-Z undo    Ctrl-Y redo    Ctrl-F find (Enter again: next)
 * Ctrl-G go to line    Ctrl-K cut line    Ctrl-U paste line
 * </pre>
 * Ctrl-S and Ctrl-Q also save and quit where a terminal lets them through: most don't, because they
 * are the terminal's own flow control (stop and start the output) and never reach the program.
 */
public class Session {

	private Stored stored;
	private Document doc;
	private final Prompter prompter;
	private String clipboard = "";
	private String lastFind = "";
	private String message = "";
	private boolean haveClip;
	/** where a copy of the text was put, when it could not be saved */
	private File recovery;

	public Session(Stored stored, Prompter prompter) {
		this.stored = stored;
		this.prompter = prompter;
		this.doc = new Document(stored.text());
	}

	public Document document() {
		return doc;
	}

	public Stored stored() {
		return stored;
	}

	/** a line for the status bar: what just happened (empty when nothing did) */
	public String message() {
		return message;
	}

	public void message(String s) {
		message = s == null ? "" : s;
	}

	public File recovery() {
		return recovery;
	}

	/** the status for the command: 0 if the text was saved or never changed, 1 if changes were left unsaved */
	public int status() {
		return doc.isClean() ? 0 : 1;
	}

	/**
	 * Do what a key says.
	 * @return false when the session is over
	 */
	public boolean handle(KeyStroke key) {
		message = "";
		KeyType type = key.getKeyType();
		if( key.isCtrlDown() && type == KeyType.Character ) {
			return control(Character.toLowerCase(key.getCharacter()));
		}
		switch( type ) {
		case Character:
			if( !key.isAltDown() ) {
				doc.insert(String.valueOf(key.getCharacter()));
			}
			break;
		case Tab:
			doc.insert("\t");
			break;
		case Enter:
			doc.insert("\n"+doc.indentOfLine());
			break;
		case Backspace:
			doc.backspace();
			break;
		case Delete:
			doc.deleteForward();
			break;
		case ArrowLeft:
			doc.left();
			break;
		case ArrowRight:
			doc.right();
			break;
		case ArrowUp:
			doc.up(1);
			break;
		case ArrowDown:
			doc.down(1);
			break;
		case PageUp:
			doc.up(page);
			break;
		case PageDown:
			doc.down(page);
			break;
		case Home:
			doc.home();
			break;
		case End:
			doc.end();
			break;
		case F2:
			save();
			break;
		case F10:
			return !quit();
		case EOF:
			// the terminal is gone: nobody to ask. Keep what there is.
			if( !doc.isClean() ) {
				keepCopy();
			}
			return false;
		default:
			break;
		}
		return true;
	}

	/** how many lines a page is: the view says */
	private int page = 20;

	public void pageSize(int lines) {
		page = Math.max(1, lines-1);
	}

	private boolean control(char c) {
		switch( c ) {
		case 's':
		case 'o':
			save();
			break;
		case 'q':
		case 'x':
			return !quit();
		case 'z':
			if( !doc.undo() ) {
				message = "Nothing to undo";
			}
			break;
		case 'y':
			if( !doc.redo() ) {
				message = "Nothing to redo";
			}
			break;
		case 'f':
			find();
			break;
		case 'g':
			goTo();
			break;
		case 'k':
			clipboard = doc.cutLine(doc.row());
			haveClip = true;
			break;
		case 'u':
			paste();
			break;
		default:
			break;
		}
		return true;
	}

	private void paste() {
		if( !haveClip ) {
			message = "Nothing cut";
			return;
		}
		int r = doc.row();
		int c = doc.col();
		doc.moveTo(r, 0);
		doc.insert(clipboard+"\n");
		doc.moveTo(r+1, c);
	}

	private void find() {
		String what = prompter.ask("Find", lastFind);
		if( what == null || what.isEmpty() ) {
			return;
		}
		lastFind = what;
		if( !doc.find(what) ) {
			message = "Not found: "+what;
		}
	}

	private void goTo() {
		String n = prompter.ask("Go to line", "");
		if( n == null ) {
			return;
		}
		try {
			doc.moveTo(Integer.parseInt(n.trim())-1, 0);
		} catch( NumberFormatException e ) {
			message = "Not a line number: "+n;
		}
	}

	// ------------------------------------------------------------------ saving

	/**
	 * Save, asking what to do if the file has changed. On a failure the text stays here, and a copy
	 * goes to a file on this machine.
	 * @return true if it was saved
	 */
	public boolean save() {
		try {
			Stored.Outcome o = stored.save(doc.text(), false);
			switch( o ) {
			case SAVED:
				return saved();
			case LOCKED:
				message = "Not saved: "+stored.file().getName()+" is locked by another process. Try again.";
				return false;
			default:
				return changedOnDisk();
			}
		} catch( IOException | RuntimeException e ) {
			return failed(e);
		}
	}

	private boolean saved() {
		doc.markClean();
		message = "Saved "+stored.file().getName();
		return true;
	}

	private boolean failed(Exception e) {
		keepCopy();
		message = "Not saved: "+e.getMessage()+(recovery == null ? "" : " (a copy of your text is in "+recovery+")");
		return false;
	}

	private boolean changedOnDisk() {
		char c = prompter.choose(stored.file().getName()+" has changed since it was read: [o]verwrite it, "
				+ "save [a]s another name, [r]eload it and lose your changes, or [c]ancel", "oarc");
		switch( c ) {
		case 'o':
			try {
				stored.save(doc.text(), true);
				return saved();
			} catch( IOException | RuntimeException e ) {
				return failed(e);
			}
		case 'a':
			return saveAs();
		case 'r':
			try {
				stored = Stored.read(stored.file());
				doc = new Document(stored.text());
				message = "Reloaded "+stored.file().getName();
			} catch( IOException e ) {
				message = "Could not reload: "+e.getMessage();
			}
			return false;
		default:
			message = "Not saved";
			return false;
		}
	}

	/** Save under another name, in the same folder. @return true if it was saved */
	public boolean saveAs() {
		String name = prompter.ask("Save as (a name in "+folderName()+")", "");
		if( name == null || name.trim().isEmpty() ) {
			message = "Not saved";
			return false;
		}
		try {
			FileSource parent = stored.file().getParentFile();
			if( parent == null || name.contains("/") ) {
				message = "Not saved: give a name, not a path";
				return false;
			}
			FileSource target = parent.getChild(name.trim());
			boolean exists = target.exists();
			if( exists && prompter.choose(name+" exists: replace it? [y]es [n]o", "yn") != 'y' ) {
				message = "Not saved";
				return false;
			}
			Stored other = exists ? Stored.replacing(target) : Stored.read(target);
			Stored.Outcome o = other.save(doc.text(), exists);
			if( o != Stored.Outcome.SAVED ) {
				message = "Not saved: "+name+" is "+(o == Stored.Outcome.LOCKED ? "locked" : "changed");
				return false;
			}
			stored = other;
			return saved();
		} catch( IOException | RuntimeException e ) {
			return failed(e);
		}
	}

	private String folderName() {
		String p = stored.file().getParent();
		return p == null ? "the same folder" : p;
	}

	/** Write the text to a file on this machine, so that what was typed is not lost. @return where, or null */
	public File keepCopy() {
		try {
			File f = Files.createTempFile("scribe-"+stored.file().getName().replaceAll("[^A-Za-z0-9._-]", "_")+"-", ".txt").toFile();
			Files.write(f.toPath(), doc.text().getBytes(StandardCharsets.UTF_8));
			recovery = f;
		} catch( IOException | RuntimeException e ) {
			recovery = null;
		}
		return recovery;
	}

	/**
	 * Ctrl-Q. Unsaved changes are asked about.
	 * @return true if the session is over
	 */
	private boolean quit() {
		if( doc.isClean() ) {
			return true;
		}
		char c = prompter.choose("Save changes to "+stored.file().getName()+"? [y]es [n]o (discard them) [c]ancel", "ync");
		switch( c ) {
		case 'y':
			return save();
		case 'n':
			return true;
		default:
			return false;
		}
	}
}
