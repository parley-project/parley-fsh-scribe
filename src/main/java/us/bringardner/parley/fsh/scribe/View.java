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

import com.googlecode.lanterna.SGR;
import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextCharacter;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import com.googlecode.lanterna.screen.Screen;

/**
 * Draws a {@link Session} on a Lanterna screen and feeds it the keys. It is also the session's
 * {@link Prompter}: questions are asked on the bottom line.
 */
public class View implements Prompter {

	static final int TAB = 4;

	private final Screen screen;
	private Session session;
	private int top;
	private int left;

	/** keys that arrive other than from the terminal (see {@link #post(KeyStroke)}) */
	private final java.util.Queue<KeyStroke> posted = new java.util.concurrent.ConcurrentLinkedQueue<>();
	private volatile boolean posting;

	public View(Screen screen) {
		this.screen = screen;
	}

	/**
	 * Let a key be given to the view from another thread: from now on the view looks for keys by
	 * polling the screen instead of waiting on it.
	 */
	public void acceptPosts() {
		posting = true;
	}

	/** Give the view a key as if it had been typed. Only after {@link #acceptPosts()}. */
	public void post(KeyStroke key) {
		posted.add(key);
	}

	/** the next key typed or posted; null when the input has ended */
	private KeyStroke nextKey() throws IOException {
		if( !posting ) {
			return screen.readInput();
		}
		for(;;) {
			KeyStroke key = posted.poll();
			if( key != null ) {
				return key;
			}
			key = screen.pollInput();
			if( key != null ) {
				return key;
			}
			try {
				Thread.sleep(15);
			} catch( InterruptedException e ) {
				Thread.currentThread().interrupt();
				return null;
			}
		}
	}

	/** Run a session on this screen until it ends. */
	public void run(Session session) throws IOException {
		this.session = session;
		boolean going = true;
		while( going ) {
			draw(null, 0);
			KeyStroke key = nextKey();
			if( key == null ) {
				break;
			}
			going = session.handle(key);
		}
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

	private void draw(String prompt, int promptCursor) throws IOException {
		screen.doResizeIfNecessary();
		TerminalSize size = screen.getTerminalSize();
		int cols = size.getColumns();
		int rows = size.getRows();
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
		TextGraphics g = screen.newTextGraphics();
		for(int y = 0; y < height && top+y < doc.lineCount(); y++) {
			String s = expand(doc.line(top+y));
			if( s.length() > left ) {
				g.putString(0, y+1, s.substring(left, Math.min(s.length(), left+cols)));
			}
		}
		highlight(doc, top, height, left, cols);
		bar(g, 0, cols, title(doc, cols));
		if( prompt != null ) {
			bar(g, rows-1, cols, prompt);
			screen.setCursorPosition(new TerminalPosition(Math.min(cols-1, promptCursor), rows-1));
		} else {
			String m = session.message();
			bar(g, rows-1, cols, m.isEmpty() ? "F2 Save F10 Quit F3 Undo F4 Redo ^F Find ^R Replace ^G Go to ^A All ^K Cut F5 Copy ^U Paste" : m);
			screen.setCursorPosition(new TerminalPosition(curCol-left, doc.row()-top+1));
		}
		screen.refresh();
	}

	/** the selected text is drawn in reverse */
	private void highlight(Document doc, int top, int height, int left, int cols) {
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
				TextCharacter c = screen.getBackCharacter(x-left, y+1);
				screen.setCharacter(x-left, y+1, c.withModifier(SGR.REVERSE));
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

	private static void bar(TextGraphics g, int y, int cols, String text) {
		g.setBackgroundColor(TextColor.ANSI.WHITE);
		g.setForegroundColor(TextColor.ANSI.BLACK);
		g.fillRectangle(new TerminalPosition(0, y), new TerminalSize(cols, 1), TextCharacter.fromCharacter(' ')[0]
				.withBackgroundColor(TextColor.ANSI.WHITE).withForegroundColor(TextColor.ANSI.BLACK));
		g.putString(0, y, text.length() > cols ? text.substring(0, cols) : text);
		g.setBackgroundColor(TextColor.ANSI.DEFAULT);
		g.setForegroundColor(TextColor.ANSI.DEFAULT);
	}

	// ------------------------------------------------------------------ asking

	@Override
	public String ask(String label, String initial) {
		StringBuilder sb = new StringBuilder(initial == null ? "" : initial);
		try {
			for(;;) {
				String shown = label+": ";
				draw(shown+sb, shown.length()+sb.length());
				KeyStroke k = nextKey();
				if( k == null || k.getKeyType() == KeyType.Escape || k.getKeyType() == KeyType.EOF ) {
					return null;
				}
				switch( k.getKeyType() ) {
				case Enter:
					return sb.toString();
				case Backspace:
					if( sb.length() > 0 ) {
						sb.setLength(sb.length()-1);
					}
					break;
				case Character:
					if( !k.isCtrlDown() && !k.isAltDown() ) {
						sb.append(k.getCharacter());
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
				draw(message, message.length());
				KeyStroke k = nextKey();
				if( k == null || k.getKeyType() == KeyType.Escape || k.getKeyType() == KeyType.EOF ) {
					return 0;
				}
				if( k.getKeyType() == KeyType.Character && !k.isCtrlDown() ) {
					char c = Character.toLowerCase(k.getCharacter());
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
