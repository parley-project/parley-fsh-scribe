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
import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import com.googlecode.lanterna.screen.Screen;
import com.googlecode.lanterna.screen.TerminalScreen;
import com.googlecode.lanterna.terminal.virtual.DefaultVirtualTerminal;

import us.bringardner.parley.files.FileSource;

/** The editor on a virtual terminal: keys in, what is on the screen and in the file out. */
public class ViewTest {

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

	private static String row(Screen screen, int y) {
		StringBuilder sb = new StringBuilder();
		for(int x = 0; x < screen.getTerminalSize().getColumns(); x++) {
			sb.append(screen.getFrontCharacter(new TerminalPosition(x, y)).getCharacter());
		}
		return sb.toString().stripTrailing();
	}

	private static KeyStroke ctrl(char c) {
		return new KeyStroke(c, true, false);
	}

	/** run the editor on the file with these keys; returns what the rows of the last screen said */
	private String[] run(String name, KeyStroke... keys) throws IOException {
		DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(new TerminalSize(60, 10));
		for(KeyStroke k : keys) {
			terminal.addInput(k);
		}
		Screen screen = new TerminalScreen(terminal);
		screen.startScreen();
		try {
			View view = new View(screen);
			Session session = new Session(Stored.read(FileSource.of(new File(dir, name))), view);
			org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(20), ()->view.run(session));
			String[] rows = new String[10];
			for(int y = 0; y < rows.length; y++) {
				rows[y] = row(screen, y);
			}
			return rows;
		} finally {
			screen.stopScreen();
		}
	}

	@Test
	public void aPostedCtrlZUndoesTheTyping() throws Exception {
		Files.write(new File(dir, "z.txt").toPath(), "one\n".getBytes(StandardCharsets.UTF_8));
		DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(new TerminalSize(60, 10));
		terminal.addInput(new KeyStroke('X', false, false));
		Screen screen = new TerminalScreen(terminal);
		screen.startScreen();
		Thread helper = null;
		try {
			View view = new View(screen);
			view.acceptPosts();
			Session session = new Session(Stored.read(FileSource.of(new File(dir, "z.txt"))), view);
			// the way the signal arrives: from another thread, then the person quits
			helper = new Thread(()->{
				try {
					Thread.sleep(300);
					view.post(ctrl('z'));
					Thread.sleep(300);
					terminal.addInput(ctrl('x'));
				} catch( InterruptedException e ) {
					Thread.currentThread().interrupt();
				}
			}, "ctrl-z test");
			helper.start();
			// with the typing undone nothing is modified, so quitting asks nothing and ends
			org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(20), ()->view.run(session));
			assertEquals("one\n", new String(Files.readAllBytes(new File(dir, "z.txt").toPath()), StandardCharsets.UTF_8));
		} finally {
			if( helper != null ) {
				helper.interrupt();
				helper.join();
			}
			screen.stopScreen();
		}
	}

	@Test
	public void typeSaveAndQuit() throws IOException {
		Files.write(new File(dir, "a.txt").toPath(), "one\ntwo\n".getBytes(StandardCharsets.UTF_8));
		String[] rows = run("a.txt", new KeyStroke('X', false, false), new KeyStroke(KeyType.Tab), ctrl('o'), ctrl('x'));
		assertEquals("X\tone\ntwo\n", new String(Files.readAllBytes(new File(dir, "a.txt").toPath()), StandardCharsets.UTF_8));
		assertTrue(rows[0].contains("Scribe"), rows[0]);
		assertTrue(rows[0].contains("a.txt"), rows[0]);
		assertTrue(rows[0].contains("Ln 1, Col 5"), rows[0]);
		assertTrue(rows[1].startsWith("X   one"), rows[1]);
		assertEquals("two", rows[2]);
		assertTrue(rows[9].contains("Saved a.txt"), rows[9]);
	}

	@Test
	public void askingGoesOnTheBottomLine() throws IOException {
		Files.write(new File(dir, "b.txt").toPath(), "1\n2\n3\n".getBytes(StandardCharsets.UTF_8));
		String[] rows = run("b.txt", ctrl('g'), new KeyStroke('3', false, false), new KeyStroke(KeyType.Enter),
				new KeyStroke('Z', false, false), ctrl('x'), new KeyStroke('n', false, false));
		assertTrue(rows[0].contains("Ln 3, Col 2"), rows[0]);
		assertTrue(rows[0].contains("[modified]"), rows[0]);
		assertEquals("1\n2\n3\n", new String(Files.readAllBytes(new File(dir, "b.txt").toPath()), StandardCharsets.UTF_8));
	}

	@Test
	public void aLongFileScrollsToTheCursor() throws IOException {
		StringBuilder sb = new StringBuilder();
		for(int i = 1; i <= 50; i++) {
			sb.append("line ").append(i).append('\n');
		}
		Files.write(new File(dir, "c.txt").toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
		String[] rows = run("c.txt", new KeyStroke(KeyType.PageDown), new KeyStroke(KeyType.PageDown), ctrl('x'));
		assertTrue(rows[0].contains("Ln 15"), rows[0]);
		assertEquals("line 8", rows[1]);
		assertEquals("line 15", rows[8]);
	}

	@Test
	public void aNewFileIsSaidToBeNew() throws IOException {
		String[] rows = run("new.txt", ctrl('x'));
		assertTrue(rows[0].contains("[new file]"), rows[0]);
		assertFalse(new File(dir, "new.txt").exists());
	}

	@Test
	public void theSelectionIsDrawnInReverse() throws IOException {
		Files.write(new File(dir, "s.txt").toPath(), "abcdef\n".getBytes(StandardCharsets.UTF_8));
		DefaultVirtualTerminal terminal = new DefaultVirtualTerminal(new TerminalSize(40, 6));
		terminal.addInput(new KeyStroke(KeyType.ArrowRight));
		terminal.addInput(new KeyStroke(KeyType.ArrowRight, false, false, true));
		terminal.addInput(new KeyStroke(KeyType.ArrowRight, false, false, true));
		terminal.addInput(ctrl('x'));
		Screen screen = new TerminalScreen(terminal);
		screen.startScreen();
		try {
			View view = new View(screen);
			Session session = new Session(Stored.read(FileSource.of(new File(dir, "s.txt"))), view);
			org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(20), ()->view.run(session));
			assertEquals("bc", session.document().selectedText());
			assertFalse(screen.getFrontCharacter(new TerminalPosition(0, 1)).getModifiers().contains(com.googlecode.lanterna.SGR.REVERSE));
			assertTrue(screen.getFrontCharacter(new TerminalPosition(1, 1)).getModifiers().contains(com.googlecode.lanterna.SGR.REVERSE));
			assertTrue(screen.getFrontCharacter(new TerminalPosition(2, 1)).getModifiers().contains(com.googlecode.lanterna.SGR.REVERSE));
			assertFalse(screen.getFrontCharacter(new TerminalPosition(3, 1)).getModifiers().contains(com.googlecode.lanterna.SGR.REVERSE));
		} finally {
			screen.stopScreen();
		}
	}
}
