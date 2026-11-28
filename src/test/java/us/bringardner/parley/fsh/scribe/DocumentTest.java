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

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

public class DocumentTest {

	@Test
	public void typingMakesTextAndOneUndoTakesBackTheWord() {
		Document d = new Document();
		for(char c : "hello".toCharArray()) {
			d.insert(String.valueOf(c));
		}
		assertEquals("hello", d.text());
		assertFalse(d.isClean());
		assertTrue(d.undo());
		assertEquals("", d.text());
		assertTrue(d.isClean());
		assertTrue(d.redo());
		assertEquals("hello", d.text());
		assertEquals(5, d.col());
	}

	@Test
	public void lineBreaksSplitAndBackspaceJoins() {
		Document d = new Document("one two");
		d.moveTo(0, 3);
		d.insert("\n");
		assertEquals("one\n two", d.text());
		assertEquals(1, d.row());
		assertEquals(0, d.col());
		d.backspace();
		assertEquals("one two", d.text());
		assertEquals(3, d.col());
		d.deleteForward();
		assertEquals("onetwo", d.text());
		assertTrue(d.undo());
		assertTrue(d.undo());
		assertEquals("one\n two", d.text());
		assertTrue(d.undo());
		assertEquals("one two", d.text());
		assertTrue(d.isClean());
	}

	@Test
	public void insertingSeveralLinesPutsTheCursorAfterThem() {
		Document d = new Document("ab");
		d.moveTo(0, 1);
		d.insert("1\n2\n3");
		assertEquals("a1\n2\n3b", d.text());
		assertEquals(2, d.row());
		assertEquals(1, d.col());
		d.undo();
		assertEquals("ab", d.text());
		assertEquals(0, d.row());
		assertEquals(1, d.col());
	}

	@Test
	public void cuttingLinesKeepsAtLeastOne() {
		Document d = new Document("a\nb\nc");
		assertEquals("c", d.cutLine(2));
		assertEquals("a\nb", d.text());
		assertEquals("a", d.cutLine(0));
		assertEquals("b", d.text());
		assertEquals("b", d.cutLine(0));
		assertEquals("", d.text());
		assertEquals(1, d.lineCount());
		d.undo();
		assertEquals("b", d.text());
	}

	@Test
	public void cleanAgainOnlyAtTheSavedText() {
		Document d = new Document("x");
		d.moveTo(0, 1);
		d.insert("a");
		d.markClean();
		assertTrue(d.isClean());
		d.insert("b");
		assertFalse(d.isClean());
		d.undo();
		assertEquals("xa", d.text());
		assertTrue(d.isClean());
		// a different change after undoing past the saved text is never "clean" by counting
		d.undo();
		d.insert("z");
		d.insert("y");
		assertFalse(d.isClean());
		d.undo();
		assertFalse(d.isClean());
	}

	@Test
	public void findGoesRoundAndStopsAfterTheMatch() {
		Document d = new Document("alpha beta\ngamma beta");
		assertTrue(d.find("beta"));
		assertEquals(0, d.row());
		assertEquals(10, d.col());
		assertTrue(d.find("beta"));
		assertEquals(1, d.row());
		assertEquals(10, d.col());
		assertTrue(d.find("beta"));
		assertEquals(0, d.row());
		assertFalse(d.find("zeta"));
		assertFalse(d.find(""));
	}

	@Test
	public void upAndDownRememberTheColumn() {
		Document d = new Document("long line here\nx\nlong line here");
		d.moveTo(0, 8);
		d.down(1);
		assertEquals(1, d.col());
		d.down(1);
		assertEquals(8, d.col());
	}

	@Test
	public void autoIndentTakesTheBlanksBeforeTheCursor() {
		Document d = new Document("\t  code");
		d.moveTo(0, 7);
		assertEquals("\t  ", d.indentOfLine());
		d.moveTo(0, 1);
		assertEquals("\t", d.indentOfLine());
	}

	@Test
	public void typingOverASelectionReplacesItAndOneUndoRestoresIt() {
		Document d = new Document("hello big world");
		d.select(0, 6, 0, 9);
		assertTrue(d.hasSelection());
		assertEquals("big", d.selectedText());
		d.insert("small");
		assertEquals("hello small world", d.text());
		assertFalse(d.hasSelection());
		assertTrue(d.undo());
		assertEquals("hello big world", d.text());
		assertTrue(d.redo());
		assertEquals("hello small world", d.text());
	}

	@Test
	public void aSelectionCanRunBackwardsAndOverLines() {
		Document d = new Document("one\ntwo\nthree");
		d.select(2, 2, 0, 1);
		assertEquals("ne\ntwo\nth", d.selectedText());
		assertArrayEquals(new int[] {0, 1}, d.selectionStart());
		assertArrayEquals(new int[] {2, 2}, d.selectionEnd());
		d.backspace();
		assertEquals("oree", d.text());
		assertFalse(d.hasSelection());
		d.undo();
		assertEquals("one\ntwo\nthree", d.text());
	}

	@Test
	public void markAndMovesMakeASelectionAndSelectAllTakesTheLot() {
		Document d = new Document("ab\ncd");
		d.moveTo(0, 1);
		d.mark();
		d.down(1);
		assertEquals("b\nc", d.selectedText());
		d.clearSelection();
		assertEquals("", d.selectedText());
		d.selectAll();
		assertEquals("ab\ncd", d.selectedText());
		d.deleteForward();
		assertEquals("", d.text());
		assertTrue(d.undo());
		assertEquals("ab\ncd", d.text());
	}

	@Test
	public void changesInAGroupAreUndoneTogether() {
		Document d = new Document("a b a");
		d.moveTo(0, 0);
		d.beginGroup();
		d.select(0, 0, 0, 1);
		d.insert("X");
		d.select(0, 4, 0, 5);
		d.insert("X");
		d.endGroup();
		assertEquals("X b X", d.text());
		assertTrue(d.undo());
		assertEquals("a b a", d.text());
		assertFalse(d.undo());
		assertTrue(d.redo());
		assertEquals("X b X", d.text());
	}

	@Test
	public void findForwardStopsAtTheEnd() {
		Document d = new Document("ab ab\nab");
		d.moveTo(0, 1);
		assertArrayEquals(new int[] {0, 3}, d.findForward("ab"));
		d.moveTo(1, 1);
		assertNull(d.findForward("ab"));
	}

	@Test
	public void changeReplacesARangeAsOneUndoAndSaysWhereItBegan() {
		Document d = new Document("one\ntwo\nthree");
		d.beginGroup();
		d.change(0, 1, 1, 1, "X");
		d.change(1, 0, 1, 1, "");
		d.endGroup();
		assertEquals("oXwo\nhree", d.text());
		assertArrayEquals(new int[] {0, 1}, d.undoPoint());
		assertTrue(d.undo());
		assertEquals("one\ntwo\nthree", d.text());
		assertNull(d.undoPoint());
		assertArrayEquals(new int[] {0, 1}, d.redoPoint());
		assertTrue(d.redo());
		assertNull(d.redoPoint());
	}
}
