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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.concurrent.LinkedBlockingQueue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import us.bringardner.fsh.spi.FullScreen;
import us.bringardner.fsh.ssh.SessionTerminal;
import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.term.screen.Screen;
import us.bringardner.parley.term.screen.Style;
import us.bringardner.parley.term.tty.Key;

/** The editor on a terminal made of streams: keys in, what is on the screen and in the file out. */
public class ViewTest {

	private static final int COLS = 60;
	private static final int ROWS = 10;

	/** keys typed ahead of time; at the end of them the editor sees the end of its keys */
	private static final class Typed extends InputStream {
		private final LinkedBlockingQueue<Integer> bytes = new LinkedBlockingQueue<>();
		private int next = -2;

		void type(String s) {
			for(byte b : s.getBytes(StandardCharsets.UTF_8)) {
				bytes.add(b & 0xff);
			}
			bytes.add(-1);
		}

		@Override
		public int available() {
			return next != -2 || !bytes.isEmpty() ? 1 : 0;
		}

		@Override
		public int read() throws IOException {
			if( next != -2 ) {
				int r = next;
				next = -2;
				return r;
			}
			try {
				return bytes.take();
			} catch (InterruptedException e) {
				throw new java.io.InterruptedIOException();
			}
		}
	}

	private File dir;

	@BeforeEach
	public void setUp() throws IOException {
		dir = Files.createTempDirectory("scribe-view").toFile();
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

	private static final String ENTER = "\r";
	private static final String TAB = "\t";
	private static final String PAGE_DOWN = "\u001b[6~";
	private static final String RIGHT = "\u001b[C";
	private static final String SHIFT_RIGHT = "\u001b[1;2C";

	private static String ctrl(char c) {
		return String.valueOf((char)(c & 0x1f));
	}

	private Session lastSession;
	private Screen lastFrame;

	/** run the editor on the file with these keys; returns the rows of the last screen */
	private Screen run(String name, int cols, int rows, String keys) throws Exception {
		Typed in = new Typed();
		in.type(keys);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		SessionTerminal terminal = new SessionTerminal(in, out);
		terminal.setSize(cols, rows);
		FileSource file = FileSource.of(new File(dir, name));
		assertTimeoutPreemptively(Duration.ofSeconds(20), ()->
			FullScreen.run(terminal, fs -> {
				View view = new View(fs);
				Session session = new Session(Stored.read(file), view);
				view.attach(session);
				// the frame the person saw before the last key: paint it before each key is handled
				boolean going = true;
				while( going ) {
					Screen frame = new Screen(cols, rows);
					view.paint(frame);
					lastFrame = frame;
					going = view.step();
				}
				lastSession = session;
			}));
		assertNotNull(lastFrame);
		return lastFrame;
	}

	private static String row(Screen screen, int y) {
		return screen.line(y).stripTrailing();
	}

	@Test
	public void typeSaveAndQuit() throws Exception {
		Files.write(new File(dir, "a.txt").toPath(), "one\ntwo\n".getBytes(StandardCharsets.UTF_8));
		Screen screen = run("a.txt", COLS, ROWS, "X"+TAB+ctrl('o')+ctrl('x'));
		assertEquals("X\tone\ntwo\n", new String(Files.readAllBytes(new File(dir, "a.txt").toPath()), StandardCharsets.UTF_8));
		assertTrue(row(screen, 0).contains("Scribe"), row(screen, 0));
		assertTrue(row(screen, 0).contains("a.txt"), row(screen, 0));
		assertTrue(row(screen, 0).contains("Ln 1, Col 5"), row(screen, 0));
		assertTrue(row(screen, 1).startsWith("X   one"), row(screen, 1));
		assertEquals("two", row(screen, 2));
		assertTrue(row(screen, 9).contains("Saved a.txt"), row(screen, 9));
	}

	@Test
	public void askingGoesOnTheBottomLine() throws Exception {
		Files.write(new File(dir, "b.txt").toPath(), "1\n2\n3\n".getBytes(StandardCharsets.UTF_8));
		Screen screen = run("b.txt", COLS, ROWS, ctrl('g')+"3"+ENTER+"Z"+ctrl('x')+"n");
		assertTrue(row(screen, 0).contains("Ln 3, Col 2"), row(screen, 0));
		assertTrue(row(screen, 0).contains("[modified]"), row(screen, 0));
		assertEquals("1\n2\n3\n", new String(Files.readAllBytes(new File(dir, "b.txt").toPath()), StandardCharsets.UTF_8));
	}

	@Test
	public void aLongFileScrollsToTheCursor() throws Exception {
		StringBuilder sb = new StringBuilder();
		for(int i = 1; i <= 50; i++) {
			sb.append("line ").append(i).append('\n');
		}
		Files.write(new File(dir, "c.txt").toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
		Screen screen = run("c.txt", COLS, ROWS, PAGE_DOWN+PAGE_DOWN+ctrl('x'));
		assertTrue(row(screen, 0).contains("Ln 15"), row(screen, 0));
		assertEquals("line 8", row(screen, 1));
		assertEquals("line 15", row(screen, 8));
	}

	@Test
	public void aNewFileIsSaidToBeNew() throws Exception {
		Screen screen = run("new.txt", COLS, ROWS, ctrl('x'));
		assertTrue(row(screen, 0).contains("[new file]"), row(screen, 0));
		assertFalse(new File(dir, "new.txt").exists());
	}

	@Test
	public void theEndOfTheKeysEndsTheSession() throws Exception {
		Files.write(new File(dir, "e.txt").toPath(), "one\n".getBytes(StandardCharsets.UTF_8));
		run("e.txt", COLS, ROWS, "X");
		assertEquals("one\n", new String(Files.readAllBytes(new File(dir, "e.txt").toPath()), StandardCharsets.UTF_8));
	}

	@Test
	public void theSelectionIsDrawnInReverse() throws Exception {
		Files.write(new File(dir, "s.txt").toPath(), "abcdef\n".getBytes(StandardCharsets.UTF_8));
		Screen screen = run("s.txt", 40, 6, RIGHT+SHIFT_RIGHT+SHIFT_RIGHT+ctrl('x'));
		assertEquals("bc", lastSession.document().selectedText());
		Style plain = screen.styleAt(0, 1);
		assertNotEquals(plain.reverse(), plain);
		assertEquals(plain, screen.styleAt(0, 1));
		assertEquals(plain.reverse(), screen.styleAt(1, 1));
		assertEquals(plain.reverse(), screen.styleAt(2, 1));
		assertEquals(plain, screen.styleAt(3, 1));
	}
}
