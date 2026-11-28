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

import java.util.ArrayList;
import java.util.List;

/**
 * The text being edited: lines, a cursor, and an undo history. It knows nothing of files or the
 * screen. Every change is one {@link #replace replace} of a range of text, so undo is the same
 * replace the other way. Columns count Java chars.
 */
public class Document {

	/** one change: the text at (row, col) that was {@code removed} became {@code inserted} */
	private static final class Change {
		final int row;
		final int col;
		final String removed;
		final String inserted;
		/** changes with the same group other than 0 are undone and redone together */
		final int group;

		Change(int row, int col, String removed, String inserted, int group) {
			this.row = row;
			this.col = col;
			this.removed = removed;
			this.inserted = inserted;
			this.group = group;
		}
	}

	private final List<String> lines = new ArrayList<>();
	private final List<Change> undo = new ArrayList<>();
	private final List<Change> redo = new ArrayList<>();
	/** the size of the undo history when the text was last saved or loaded; -1 if it can't be reached by undo */
	private int cleanMark = 0;
	/** typing continues the last change (so one undo takes back a word, not a letter) */
	private boolean coalesce;
	private int row;
	private int col;
	/** the column the cursor goes back to when it moves through a shorter line */
	private int wantedCol;
	/** the other end of the selection (the cursor is one end), or -1 when nothing is selected */
	private int anchorRow = -1;
	private int anchorCol;
	private int group;
	private int nextGroup = 1;
	private int depth;

	public Document() {
		lines.add("");
	}

	/** @param text the whole text, with \n between lines (no \r) */
	public Document(String text) {
		lines.clear();
		int start = 0;
		for(;;) {
			int nl = text.indexOf('\n', start);
			if( nl < 0 ) {
				lines.add(text.substring(start));
				break;
			}
			lines.add(text.substring(start, nl));
			start = nl+1;
		}
	}

	public int lineCount() {
		return lines.size();
	}

	public String line(int n) {
		return lines.get(n);
	}

	public int row() {
		return row;
	}

	public int col() {
		return col;
	}

	/** the whole text, with \n between lines */
	public String text() {
		return String.join("\n", lines);
	}

	// ------------------------------------------------------------------ changing

	/** Put the cursor at a position, held inside the text. */
	public void moveTo(int r, int c) {
		clearSelection();
		place(r, c);
	}

	/** Put the cursor at a position, held inside the text, and leave the selection as it is. */
	private void place(int r, int c) {
		row = Math.max(0, Math.min(r, lines.size()-1));
		col = Math.max(0, Math.min(c, lines.get(row).length()));
		wantedCol = col;
		coalesce = false;
	}

	/** Type text at the cursor (it may hold \n). */
	public void insert(String text) {
		if( hasSelection() ) {
			beginGroup();
			try {
				deleteSelection();
				insert(text);
			} finally {
				endGroup();
			}
			return;
		}
		if( text.isEmpty() ) {
			return;
		}
		boolean joins = coalesce && text.indexOf('\n') < 0 && !undo.isEmpty() && continues(undo.get(undo.size()-1));
		if( joins ) {
			Change last = undo.remove(undo.size()-1);
			Change merged = new Change(last.row, last.col, "", last.inserted+text, 0);
			apply(row, col, row, col, text, false);
			undo.add(merged);
		} else {
			apply(row, col, row, col, text, true);
		}
		coalesce = text.indexOf('\n') < 0;
	}

	private boolean continues(Change last) {
		return last.removed.isEmpty() && last.inserted.indexOf('\n') < 0 && last.row == row
				&& last.col+last.inserted.length() == col;
	}

	/** Take away the character before the cursor (the end of the previous line at column 0). */
	public void backspace() {
		if( deleteSelection() ) {
			return;
		}
		if( col > 0 ) {
			apply(row, col-1, row, col, "", true);
		} else if( row > 0 ) {
			apply(row-1, lines.get(row-1).length(), row, 0, "", true);
		}
		coalesce = false;
	}

	/** Take away the character at the cursor (the line break at the end of a line). */
	public void deleteForward() {
		if( deleteSelection() ) {
			return;
		}
		if( col < lines.get(row).length() ) {
			apply(row, col, row, col+1, "", true);
		} else if( row < lines.size()-1 ) {
			apply(row, col, row+1, 0, "", true);
		}
		coalesce = false;
	}

	/** Take away line n, line break and all; the text keeps at least one line. @return the line */
	public String cutLine(int n) {
		String ret = lines.get(n);
		if( lines.size() == 1 ) {
			apply(0, 0, 0, ret.length(), "", true);
		} else if( n < lines.size()-1 ) {
			apply(n, 0, n+1, 0, "", true);
		} else {
			apply(n-1, lines.get(n-1).length(), n, ret.length(), "", true);
		}
		coalesce = false;
		return ret;
	}

	/** The text from one position to another, with \n between lines. */
	public String slice(int r1, int c1, int r2, int c2) {
		if( r1 == r2 ) {
			return lines.get(r1).substring(c1, c2);
		}
		StringBuilder sb = new StringBuilder(lines.get(r1).substring(c1));
		for(int r = r1+1; r < r2; r++) {
			sb.append('\n').append(lines.get(r));
		}
		return sb.append('\n').append(lines.get(r2), 0, c2).toString();
	}

	private void apply(int r1, int c1, int r2, int c2, String text, boolean record) {
		String removed = slice(r1, c1, r2, c2);
		replace(r1, c1, r2, c2, text);
		if( record ) {
			if( cleanMark > undo.size() ) {
				cleanMark = -1;
			}
			undo.add(new Change(r1, c1, removed, text, group));
			redo.clear();
		}
	}

	/**
	 * Replace the text from (r1,c1) to (r2,c2) by other text, as one change that undo takes back. The
	 * cursor is left after the new text. For an editor that moves the cursor itself (parley-fsh-vi).
	 */
	public void change(int r1, int c1, int r2, int c2, String text) {
		clearSelection();
		apply(r1, c1, r2, c2, text, true);
		coalesce = false;
	}

	/** Replace the text from (r1,c1) to (r2,c2) and leave the cursor after the new text. */
	private void replace(int r1, int c1, int r2, int c2, String text) {
		String pre = lines.get(r1).substring(0, c1)+text;
		String tail = lines.get(r2).substring(c2);
		for(int i = r2; i >= r1; i--) {
			lines.remove(i);
		}
		int at = r1;
		int start = 0;
		for(int nl = pre.indexOf('\n'); nl >= 0; nl = pre.indexOf('\n', start)) {
			lines.add(at++, pre.substring(start, nl));
			start = nl+1;
		}
		lines.add(at, pre.substring(start)+tail);
		row = at;
		col = pre.length()-start;
		wantedCol = col;
	}

	// ------------------------------------------------------------------ undo

	public boolean undo() {
		if( undo.isEmpty() ) {
			return false;
		}
		clearSelection();
		int g = undo.get(undo.size()-1).group;
		do {
			Change c = undo.remove(undo.size()-1);
			redo.add(c);
			revert(c);
		} while( g != 0 && !undo.isEmpty() && undo.get(undo.size()-1).group == g );
		coalesce = false;
		return true;
	}

	public boolean redo() {
		if( redo.isEmpty() ) {
			return false;
		}
		clearSelection();
		int g = redo.get(redo.size()-1).group;
		do {
			Change c = redo.remove(redo.size()-1);
			undo.add(c);
			int[] end = endOf(c.row, c.col, c.removed);
			replace(c.row, c.col, end[0], end[1], c.inserted);
		} while( g != 0 && !redo.isEmpty() && redo.get(redo.size()-1).group == g );
		coalesce = false;
		return true;
	}

	/**
	 * Where the change (or, for a group, the first change of the group) that {@link #undo} would
	 * take back begins.
	 * @return {row, col}, or null if there is nothing to undo
	 */
	public int[] undoPoint() {
		if( undo.isEmpty() ) {
			return null;
		}
		int i = undo.size()-1;
		int g = undo.get(i).group;
		while( g != 0 && i > 0 && undo.get(i-1).group == g ) {
			i--;
		}
		return new int[] {undo.get(i).row, undo.get(i).col};
	}

	/** Where the change (or the first of its group) that {@link #redo} would do again begins; null if none. */
	public int[] redoPoint() {
		if( redo.isEmpty() ) {
			return null;
		}
		Change c = redo.get(redo.size()-1);
		return new int[] {c.row, c.col};
	}

	/** The changes made until {@link #endGroup} are undone, and redone, as one. */
	public void beginGroup() {
		if( depth++ == 0 ) {
			group = nextGroup++;
		}
		coalesce = false;
	}

	/** Ends the group the matching {@link #beginGroup} began (groups may be nested: the outer one counts). */
	public void endGroup() {
		if( depth > 0 && --depth == 0 ) {
			group = 0;
		}
		coalesce = false;
	}

	private void revert(Change c) {
		int[] end = endOf(c.row, c.col, c.inserted);
		replace(c.row, c.col, end[0], end[1], c.removed);
	}

	/** where text that starts at (r,c) ends */
	private static int[] endOf(int r, int c, String text) {
		int nl = text.lastIndexOf('\n');
		if( nl < 0 ) {
			return new int[] {r, c+text.length()};
		}
		int rows = 0;
		for(int i = text.indexOf('\n'); i >= 0; i = text.indexOf('\n', i+1)) {
			rows++;
		}
		return new int[] {r+rows, text.length()-nl-1};
	}

	// ------------------------------------------------------------------ saved or not

	/** The text is as it was when it was saved (or loaded). */
	public boolean isClean() {
		return cleanMark == undo.size();
	}

	/** Call when the text has been saved. */
	public void markClean() {
		cleanMark = undo.size();
		coalesce = false;
	}

	// ------------------------------------------------------------------ moving

	public void left() {
		if( col > 0 ) {
			col--;
		} else if( row > 0 ) {
			row--;
			col = lines.get(row).length();
		}
		wantedCol = col;
		coalesce = false;
	}

	public void right() {
		if( col < lines.get(row).length() ) {
			col++;
		} else if( row < lines.size()-1 ) {
			row++;
			col = 0;
		}
		wantedCol = col;
		coalesce = false;
	}

	public void up(int n) {
		vertical(-n);
	}

	public void down(int n) {
		vertical(n);
	}

	private void vertical(int n) {
		row = Math.max(0, Math.min(row+n, lines.size()-1));
		col = Math.min(wantedCol, lines.get(row).length());
		coalesce = false;
	}

	public void home() {
		// first press: the first non-blank; again: the very start
		String s = lines.get(row);
		int first = 0;
		while( first < s.length() && (s.charAt(first) == ' ' || s.charAt(first) == '\t') ) {
			first++;
		}
		col = col == first ? 0 : first;
		wantedCol = col;
		coalesce = false;
	}

	public void end() {
		col = lines.get(row).length();
		wantedCol = col;
		coalesce = false;
	}

	public void top() {
		moveTo(0, 0);
	}

	public void bottom() {
		moveTo(lines.size()-1, lines.get(lines.size()-1).length());
	}

	/** the leading blanks of the cursor's line (so a new line can start the same way) */
	public String indentOfLine() {
		String s = lines.get(row);
		int i = 0;
		while( i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == '\t') ) {
			i++;
		}
		return s.substring(0, Math.min(i, col));
	}

	// ------------------------------------------------------------------ selecting

	public boolean hasSelection() {
		return anchorRow >= 0 && (anchorRow != row || anchorCol != col);
	}

	/** Start (or go on with) a selection at the cursor: the moves that follow extend it. */
	public void mark() {
		if( anchorRow < 0 ) {
			anchorRow = row;
			anchorCol = col;
		}
	}

	public void clearSelection() {
		anchorRow = -1;
	}

	/** Select from one position to another; the cursor goes to the second. */
	public void select(int r1, int c1, int r2, int c2) {
		place(r1, c1);
		anchorRow = row;
		anchorCol = col;
		place(r2, c2);
	}

	public void selectAll() {
		select(0, 0, lines.size()-1, lines.get(lines.size()-1).length());
	}

	/** where the selection starts: {row, col}, the earlier end; null if nothing is selected */
	public int[] selectionStart() {
		if( !hasSelection() ) {
			return null;
		}
		return before(anchorRow, anchorCol, row, col) ? new int[] {anchorRow, anchorCol} : new int[] {row, col};
	}

	/** where the selection ends: {row, col}, the later end; null if nothing is selected */
	public int[] selectionEnd() {
		if( !hasSelection() ) {
			return null;
		}
		return before(anchorRow, anchorCol, row, col) ? new int[] {row, col} : new int[] {anchorRow, anchorCol};
	}

	private static boolean before(int r1, int c1, int r2, int c2) {
		return r1 < r2 || (r1 == r2 && c1 <= c2);
	}

	/** the selected text, with \n between lines; empty if nothing is selected */
	public String selectedText() {
		int[] a = selectionStart();
		if( a == null ) {
			return "";
		}
		int[] b = selectionEnd();
		return slice(a[0], a[1], b[0], b[1]);
	}

	/** Take away the selected text. @return false if nothing was selected */
	public boolean deleteSelection() {
		int[] a = selectionStart();
		if( a == null ) {
			clearSelection();
			return false;
		}
		int[] b = selectionEnd();
		clearSelection();
		apply(a[0], a[1], b[0], b[1], "", true);
		coalesce = false;
		return true;
	}

	// ------------------------------------------------------------------ searching

	/**
	 * Find text, looking from the cursor on and round to the start again.
	 * @return true if it was found; the cursor is then after it
	 */
	/**
	 * Where text is, looking from the cursor on to the end (not round again).
	 * @return {row, col} of the start of the match, or null
	 */
	public int[] findForward(String what) {
		if( what.isEmpty() ) {
			return null;
		}
		for(int r = row; r < lines.size(); r++) {
			int at = lines.get(r).indexOf(what, r == row ? col : 0);
			if( at >= 0 ) {
				return new int[] {r, at};
			}
		}
		return null;
	}

	public boolean find(String what) {
		if( what.isEmpty() ) {
			return false;
		}
		int n = lines.size();
		for(int i = 0; i <= n; i++) {
			int r = (row+i)%n;
			int from = i == 0 ? col : 0;
			String s = lines.get(r);
			if( i == n ) {
				// back on the cursor's line: what is before the cursor
				int at = s.indexOf(what);
				if( at >= 0 && at < col ) {
					moveTo(r, at+what.length());
					return true;
				}
				return false;
			}
			int at = s.indexOf(what, from);
			if( at >= 0 ) {
				moveTo(r, at+what.length());
				return true;
			}
		}
		return false;
	}
}
