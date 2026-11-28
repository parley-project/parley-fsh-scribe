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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Deque;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;

import us.bringardner.parley.files.FileSource;

public class SessionTest {

	/** answers the session's questions from a list, and remembers what was asked */
	private static final class Answers implements Prompter {
		final Deque<String> lines = new ArrayDeque<>();
		final Deque<Character> keys = new ArrayDeque<>();
		final StringBuilder asked = new StringBuilder();

		@Override
		public String ask(String label, String initial) {
			asked.append(label).append('\n');
			return lines.poll();
		}

		@Override
		public char choose(String message, String keyLetters) {
			asked.append(message).append('\n');
			Character c = keys.poll();
			return c == null ? 0 : c;
		}
	}

	private File dir;
	private Answers answers;

	@BeforeEach
	public void setUp() throws IOException {
		dir = Files.createTempDirectory("scribe-session").toFile();
		answers = new Answers();
	}

	@AfterEach
	public void tearDown() {
		File[] kids = dir.listFiles();
		if( kids != null ) {
			for(File kid : kids) {
				kid.delete();
			}
		}
		dir.delete();
	}

	private Session open(String name, String content) throws IOException {
		File f = new File(dir, name);
		if( content != null ) {
			Files.write(f.toPath(), content.getBytes(StandardCharsets.UTF_8));
		}
		return new Session(Stored.read(FileSource.of(f)), answers);
	}

	private String disk(String name) throws IOException {
		return new String(Files.readAllBytes(new File(dir, name).toPath()), StandardCharsets.UTF_8);
	}

	private static void type(Session s, String text) {
		for(char c : text.toCharArray()) {
			s.handle(c == '\n' ? new KeyStroke(KeyType.Enter) : new KeyStroke(c, false, false));
		}
	}

	private static boolean ctrl(Session s, char c) {
		return s.handle(new KeyStroke(c, true, false));
	}

	@Test
	public void typeAndSave() throws IOException {
		Session s = open("a.txt", "one\n");
		s.document().bottom();
		type(s, " two");
		assertTrue(ctrl(s, 's'));
		assertEquals("one two\n", disk("a.txt"));
		assertTrue(s.document().isClean());
		assertEquals(0, s.status());
		assertEquals("Saved a.txt", s.message().isEmpty() ? "" : s.message());
	}

	@Test
	public void theFunctionKeysAndTheEditorKeysSaveAndQuitToo() throws IOException {
		Session s = open("a.txt", "one\n");
		type(s, "a");
		assertTrue(s.handle(new KeyStroke(KeyType.F2)));
		assertEquals("aone\n", disk("a.txt"));
		type(s, "b");
		assertTrue(ctrl(s, 'o'));
		assertEquals("abone\n", disk("a.txt"));
		type(s, "c");
		answers.keys.add('n');
		assertFalse(s.handle(new KeyStroke(KeyType.F10)));
		assertEquals("abone\n", disk("a.txt"));
	}

	@Test
	public void quitAsksAboutChangesAndNoDiscardsThem() throws IOException {
		Session s = open("a.txt", "one\n");
		type(s, "x");
		answers.keys.add('c');
		assertTrue(ctrl(s, 'q'));
		answers.keys.add('n');
		assertFalse(ctrl(s, 'q'));
		assertEquals("one\n", disk("a.txt"));
		assertEquals(1, s.status());
	}

	@Test
	public void quitWithYesSavesFirst() throws IOException {
		Session s = open("a.txt", "one\n");
		type(s, "x");
		answers.keys.add('y');
		assertFalse(ctrl(s, 'q'));
		assertEquals("xone\n", disk("a.txt"));
		assertEquals(0, s.status());
	}

	@Test
	public void quitWithNothingChangedAsksNothing() throws IOException {
		Session s = open("a.txt", "one\n");
		assertFalse(ctrl(s, 'q'));
		assertEquals("", answers.asked.toString());
		assertEquals(0, s.status());
	}

	@Test
	public void aFileChangedByAnotherCanBeOverwrittenOrSavedAsOrReloaded() throws IOException {
		Session s = open("a.txt", "one\n");
		type(s, "mine ");
		Files.write(new File(dir, "a.txt").toPath(), "theirs, longer\n".getBytes(StandardCharsets.UTF_8));

		answers.keys.add('c');
		assertFalse(s.save());
		assertEquals("theirs, longer\n", disk("a.txt"));
		assertFalse(s.document().isClean());

		answers.keys.add('a');
		answers.lines.add("mine.txt");
		assertTrue(s.save());
		assertEquals("mine one\n", disk("mine.txt"));
		assertEquals("theirs, longer\n", disk("a.txt"));

		type(s, "more ");
		Files.write(new File(dir, "mine.txt").toPath(), "changed again\n".getBytes(StandardCharsets.UTF_8));
		answers.keys.add('o');
		assertTrue(s.save());
		assertEquals("mine more one\n", disk("mine.txt"));

		type(s, "x");
		Files.write(new File(dir, "mine.txt").toPath(), "third change here\n".getBytes(StandardCharsets.UTF_8));
		answers.keys.add('r');
		assertFalse(s.save());
		assertEquals("third change here", s.document().text());
		assertTrue(s.document().isClean());
	}

	@Test
	public void aFailedSaveKeepsTheTextAndACopy() throws IOException {
		File f = new File(dir, "a.txt");
		Files.write(f.toPath(), "one\n".getBytes(StandardCharsets.UTF_8));
		Session s = new Session(Stored.read(TestFiles.failingWrites(FileSource.of(f))), answers);
		type(s, "typed with care");
		assertFalse(s.save());
		assertFalse(s.document().isClean());
		assertTrue(s.message().contains("the disk is on fire"), s.message());
		File copy = s.recovery();
		try {
			assertNotNull(copy);
			assertTrue(new String(Files.readAllBytes(copy.toPath()), StandardCharsets.UTF_8).contains("typed with care"));
		} finally {
			if( copy != null ) {
				copy.delete();
			}
		}
		assertEquals("one\n", disk("a.txt"));
	}

	@Test
	public void saveAsRefusesAPathAndAsksBeforeReplacing() throws IOException {
		Session s = open("a.txt", "one\n");
		type(s, "x");
		answers.lines.add("sub/b.txt");
		assertFalse(s.saveAs());
		assertTrue(s.message().contains("not a path"));
		Files.write(new File(dir, "b.txt").toPath(), "old\n".getBytes(StandardCharsets.UTF_8));
		answers.lines.add("b.txt");
		answers.keys.add('n');
		assertFalse(s.saveAs());
		assertEquals("old\n", disk("b.txt"));
		answers.lines.add("b.txt");
		answers.keys.add('y');
		assertTrue(s.saveAs());
		assertEquals("xone\n", disk("b.txt"));
	}

	@Test
	public void cutPasteFindGoTo() throws IOException {
		Session s = open("a.txt", "a\nb\nc\nd\n");
		s.document().moveTo(1, 0);
		ctrl(s, 'k');
		assertEquals("a\nc\nd", s.document().text());
		s.document().moveTo(2, 0);
		ctrl(s, 'u');
		assertEquals("a\nc\nb\nd", s.document().text());
		answers.lines.add("d");
		ctrl(s, 'f');
		assertEquals(3, s.document().row());
		answers.lines.add("nope");
		ctrl(s, 'f');
		assertTrue(s.message().startsWith("Not found"));
		answers.lines.add("2");
		ctrl(s, 'g');
		assertEquals(1, s.document().row());
		answers.lines.add("x");
		ctrl(s, 'g');
		assertTrue(s.message().startsWith("Not a line number"));
		ctrl(s, 'z');
		assertEquals("a\nc\nd", s.document().text());
		ctrl(s, 'y');
		assertEquals("a\nc\nb\nd", s.document().text());
	}

	@Test
	public void enterKeepsTheIndent() throws IOException {
		Session s = open("a.txt", "  code\n");
		s.document().end();
		s.handle(new KeyStroke(KeyType.Enter));
		type(s, "x");
		assertEquals("  code\n  x", s.document().text());
	}

	@Test
	public void theEndOfTheInputKeepsTheTextAndEnds() throws IOException {
		Session s = open("a.txt", "one\n");
		type(s, "typed");
		File copy;
		assertFalse(s.handle(new KeyStroke(KeyType.EOF)));
		copy = s.recovery();
		try {
			assertNotNull(copy);
			assertTrue(new String(Files.readAllBytes(copy.toPath()), StandardCharsets.UTF_8).startsWith("typedone"));
		} finally {
			if( copy != null ) {
				copy.delete();
			}
		}
		assertEquals(1, s.status());
	}

	private static KeyStroke shift(KeyType t) {
		return new KeyStroke(t, false, false, true);
	}

	@Test
	public void shiftMovesSelectAndCopyCutPasteWork() throws IOException {
		Session s = open("a.txt", "one two\n");
		s.handle(shift(KeyType.ArrowRight));
		s.handle(shift(KeyType.ArrowRight));
		s.handle(shift(KeyType.ArrowRight));
		assertEquals("one", s.document().selectedText());
		ctrl(s, 'c');
		s.handle(new KeyStroke(KeyType.End));
		assertFalse(s.document().hasSelection());
		ctrl(s, 'v');
		assertEquals("one twoone", s.document().text());
		// cut a selection, paste it back at the start
		s.document().select(0, 3, 0, 7);
		ctrl(s, 'k');
		assertEquals("oneone", s.document().text());
		s.document().moveTo(0, 0);
		ctrl(s, 'u');
		assertEquals(" twooneone", s.document().text());
	}

	@Test
	public void copyOfNothingSelectedTakesTheLineAndPastesItAbove() throws IOException {
		Session s = open("a.txt", "a\nb\n");
		s.document().moveTo(1, 0);
		ctrl(s, 'c');
		s.document().moveTo(0, 0);
		ctrl(s, 'u');
		assertEquals("b\na\nb", s.document().text());
	}

	@Test
	public void pasteWithNothingKeptSaysSo() throws IOException {
		Session s = open("a.txt", "a\n");
		ctrl(s, 'u');
		assertEquals("a", s.document().text());
		assertTrue(s.message().startsWith("Nothing"));
	}

	@Test
	public void ctrlASelectsAllAndEscapeDropsIt() throws IOException {
		Session s = open("a.txt", "a\nb\n");
		ctrl(s, 'a');
		assertEquals("a\nb", s.document().selectedText());
		s.handle(new KeyStroke(KeyType.Escape));
		assertFalse(s.document().hasSelection());
	}

	@Test
	public void replaceAsksOnEachMatchAndIsOneUndo() throws IOException {
		Session s = open("a.txt", "cat cat\ncat dog cat\n");
		answers.lines.add("cat");
		answers.lines.add("bird");
		answers.keys.add('n');
		answers.keys.add('y');
		answers.keys.add('a');
		ctrl(s, 'r');
		assertEquals("cat bird\nbird dog bird", s.document().text());
		assertEquals("Replaced 3 matches", s.message());
		assertTrue(s.document().undo());
		// everything the one command replaced is one undo
		assertEquals("cat cat\ncat dog cat", s.document().text());
	}

	@Test
	public void replaceCanBeCancelledAndDeletesWithAnEmptyReplacement() throws IOException {
		Session s = open("a.txt", "x-x-x\n");
		answers.lines.add("x");
		answers.lines.add("");
		answers.keys.add('c');
		ctrl(s, 'r');
		assertEquals("x-x-x", s.document().text());
		assertEquals("Nothing replaced", s.message());
		s.document().moveTo(0, 0);
		answers.lines.add("x");
		answers.lines.add("");
		answers.keys.add('a');
		ctrl(s, 'r');
		assertEquals("--", s.document().text());
	}

	@Test
	public void replaceOfTextThatIsNotThereSaysNothingReplaced() throws IOException {
		Session s = open("a.txt", "abc\n");
		answers.lines.add("zzz");
		answers.lines.add("y");
		ctrl(s, 'r');
		assertEquals("Nothing replaced", s.message());
		assertEquals("abc", s.document().text());
	}

	@Test
	public void theFunctionKeysUndoRedoCopyAndPaste() throws IOException {
		Session s = open("a.txt", "one\n");
		type(s, "ab");
		assertEquals("abone", s.document().text());
		s.handle(new KeyStroke(KeyType.F3));
		assertEquals("one", s.document().text());
		s.handle(new KeyStroke(KeyType.F4));
		assertEquals("abone", s.document().text());
		s.document().select(0, 0, 0, 2);
		s.handle(new KeyStroke(KeyType.F5));
		s.document().moveTo(0, 5);
		s.handle(new KeyStroke(KeyType.F6));
		assertEquals("aboneab", s.document().text());
	}
}
