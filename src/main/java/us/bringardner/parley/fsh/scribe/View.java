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

import java.io.IOException;

import us.bringardner.fsh.spi.FullScreen;
import us.bringardner.parley.term.screen.Rect;
import us.bringardner.parley.term.screen.Screen;
import us.bringardner.parley.term.screen.Style;
import us.bringardner.parley.term.tty.Key;

/**
 * Draws a {@link Session} on a terminal (parley-term's screen, through {@link FullScreen}) and feeds
 * it the keys. It is also the session's {@link Prompter}: questions are asked on the bottom line.
 */
public class View implements Prompter {

	static final int TAB = 4;

	private static final Style BAR = Style.NORMAL.fg(Style.BLACK).bg(Style.WHITE);

	private final FullScreen terminal;
	private Session session;
	private int top;
	private int left;
	/** what is asked on the bottom line, or null */
	private String prompt;
	private int promptCursor;

	public View(FullScreen terminal) {
		this.terminal = terminal;
		terminal.setRenderer(this::paint);
	}

	/** Run a session on this screen until it ends. */
	public void run(Session session) throws IOException {
		attach(session);
		boolean going = true;
		while( going ) {
			going = step();
		}
	}

	/** the session this view draws; its page size is known before the first key, not only after the first paint */
	void attach(Session session) throws IOException {
		this.session = session;
		session.pageSize(Math.max(1, terminal.size()[1]-2));
	}

	/** wait for one key and do what it says; false when the session is over */
	boolean step() throws IOException {
		prompt = null;
		// (null: the keys ended, the terminal is gone)
		return session.handle(terminal.nextKey());
	}

	// ------------------------------------------------------------------ drawing

	/** the text of a line as it is drawn: a tab is blanks to the next tab stop, a char that isn't printable is ? */
	static String expand(String line) {
		StringBuilder sb = new StringBuilder(line.length()+8);
		for(int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if( c == '\t' ) {
				do {
					sb.append(' ');
				} while( sb.length()%TAB != 0 );
			} else if( c < ' ' || c == 0x7f || Character.isSurrogate(c) ) {
				sb.append('?');
			} else {
				sb.append(c);
			}
		}
		return sb.toString();
	}

	/** the screen column of a position in a line */
	static int displayCol(String line, int col) {
		return expand(line.substring(0, Math.min(col, line.length()))).length();
	}

	void paint(Screen screen) {
		int cols = screen.width();
		int rows = screen.height();
		int height = Math.max(1, rows-2);
		session.pageSize(height);
		Document doc = session.document();

		int curCol = displayCol(doc.line(doc.row()), doc.col());
		if( doc.row() < top ) {
			top = doc.row();
		} else if( doc.row() >= top+height ) {
			top = doc.row()-height+1;
		}
		if( curCol < left ) {
			left = curCol;
		} else if( curCol >= left+cols ) {
			left = curCol-cols+1;
		}

		screen.clear();
		for(int y = 0; y < height && top+y < doc.lineCount(); y++) {
			String s = expand(doc.line(top+y));
			if( s.length() > left ) {
				screen.text(0, y+1, s.substring(left, Math.min(s.length(), left+cols)), Style.NORMAL, cols);
			}
		}
		highlight(screen, doc, top, height, left, cols);
		bar(screen, 0, cols, title(doc, cols));
		if( prompt != null ) {
			bar(screen, rows-1, cols, prompt);
			screen.cursor(Math.min(cols-1, promptCursor), rows-1);
		} else {
			String m = session.message();
			bar(screen, rows-1, cols, m.isEmpty() ? "^O Save ^X Quit ^Z Undo ^Y Redo ^F Find ^R Replace ^G Go to ^A All ^K Cut ^C Copy ^U Paste" : m);
			screen.cursor(curCol-left, doc.row()-top+1);
		}
	}

	/** the selected text is drawn in reverse */
	private static void highlight(Screen screen, Document doc, int top, int height, int left, int cols) {
		int[] a = doc.selectionStart();
		if( a == null ) {
			return;
		}
		int[] b = doc.selectionEnd();
		for(int y = 0; y < height && top+y < doc.lineCount(); y++) {
			int r = top+y;
			if( r < a[0] || r > b[0] ) {
				continue;
			}
			String line = doc.line(r);
			int from = displayCol(line, r == a[0] ? a[1] : 0);
			// a selected line break shows as one more blank
			int to = r == b[0] ? displayCol(line, b[1]) : displayCol(line, line.length())+1;
			for(int x = Math.max(from, left); x < Math.min(to, left+cols); x++) {
				int c = screen.charAt(x-left, y+1);
				screen.set(x-left, y+1, c == 0 ? ' ' : c, screen.styleAt(x-left, y+1).reverse());
			}
		}
	}

	/** the file's name on the left (its start cut off if it is long) and what matters about it on the right */
	String title(Document doc, int cols) {
		Stored st = session.stored();
		StringBuilder right = new StringBuilder();
		if( !doc.isClean() ) {
			right.append("[modified]  ");
		}
		if( !st.existed() ) {
			right.append("[new file]  ");
		}
		if( "\r\n".equals(st.lineEnding()) ) {
			right.append("[CRLF]  ");
		}
		right.append("Ln ").append(doc.row()+1).append(", Col ").append(displayCol(doc.line(doc.row()), doc.col())+1).append(' ');
		String left = " Scribe  "+st.file().getAbsolutePath();
		int room = cols-right.length()-1;
		if( left.length() > room ) {
			String head = " Scribe  \u2026";
			int keep = Math.max(0, room-head.length());
			String path = st.file().getAbsolutePath();
			left = head+path.substring(Math.max(0, path.length()-keep));
		}
		StringBuilder sb = new StringBuilder(left);
		while( sb.length() < cols-right.length() ) {
			sb.append(' ');
		}
		return sb.append(right).toString();
	}

	private static void bar(Screen screen, int y, int cols, String text) {
		screen.line(new Rect(0, y, cols, 1), text.length() > cols ? text.substring(0, cols) : text, BAR);
	}

	// ------------------------------------------------------------------ asking

	@Override
	public String ask(String label, String initial) {
		StringBuilder sb = new StringBuilder(initial == null ? "" : initial);
		try {
			for(;;) {
				String shown = label+": ";
				prompt = shown+sb;
				promptCursor = shown.length()+sb.length();
				Key k = terminal.nextKey();
				if( k == null || k.is(Key.Code.ESC) ) {
					return null;
				}
				switch( k.code ) {
				case ENTER:
					return sb.toString();
				case BACKSPACE:
					if( sb.length() > 0 ) {
						sb.setLength(sb.length()-1);
					}
					break;
				case CHAR:
					if( !k.ctrl && !k.alt ) {
						sb.appendCodePoint(k.ch);
					}
					break;
				default:
					break;
				}
			}
		} catch( IOException e ) {
			return null;
		}
	}

	@Override
	public char choose(String message, String keys) {
		try {
			for(;;) {
				prompt = message;
				promptCursor = message.length();
				Key k = terminal.nextKey();
				if( k == null || k.is(Key.Code.ESC) ) {
					return 0;
				}
				if( k.isPlainChar() ) {
					char c = Character.toLowerCase((char)k.ch);
					if( keys.indexOf(c) >= 0 ) {
						return c;
					}
				}
			}
		} catch( IOException e ) {
			return 0;
		}
	}
}
