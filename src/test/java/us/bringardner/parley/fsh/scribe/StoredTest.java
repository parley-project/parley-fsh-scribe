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
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.lock.FileSourceLock;
import us.bringardner.parley.files.memory.MemoryFileSourceFactory;

public class StoredTest {

	private File dir;

	@BeforeEach
	public void makeDir() throws IOException {
		dir = Files.createTempDirectory("scribe-test").toFile();
	}

	@AfterEach
	public void removeDir() {
		File[] kids = dir.listFiles();
		if( kids != null ) {
			for(File kid : kids) {
				kid.delete();
			}
		}
		dir.delete();
	}

	private FileSource local(String name, String content) throws IOException {
		File f = new File(dir, name);
		if( content != null ) {
			Files.write(f.toPath(), content.getBytes(StandardCharsets.UTF_8));
		}
		return FileSource.of(f);
	}

	private static String read(FileSource f) throws IOException {
		try (java.io.InputStream in = f.getInputStream()) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	@Test
	public void aFileKeepsItsLineEndingsAndItsLastLineBreak() throws IOException {
		FileSource crlf = local("a.txt", "one\r\ntwo\r\n");
		Stored s = Stored.read(crlf);
		assertEquals("one\ntwo", s.text());
		assertEquals("\r\n", s.lineEnding());
		assertEquals(Stored.Outcome.SAVED, s.save("one\ntwo\nthree", false));
		assertEquals("one\r\ntwo\r\nthree\r\n", read(crlf));

		FileSource noEnd = local("b.txt", "x\ny");
		Stored n = Stored.read(noEnd);
		assertEquals(Stored.Outcome.SAVED, n.save("x\ny\nz", false));
		assertEquals("x\ny\nz", read(noEnd));

		FileSource bom = local("c.txt", "﻿hi\n");
		Stored b = Stored.read(bom);
		assertEquals("hi", b.text());
		assertEquals(Stored.Outcome.SAVED, b.save("hello", false));
		assertEquals("﻿hello\n", read(bom));
	}

	@Test
	public void emptyAndBlankFilesComeBackAsTheyWere() throws IOException {
		FileSource empty = local("e.txt", "");
		Stored e = Stored.read(empty);
		assertEquals(Stored.Outcome.SAVED, e.save("", false));
		assertEquals("", read(empty));
		FileSource blank = local("f.txt", "\n");
		Stored f = Stored.read(blank);
		assertEquals("", f.text());
		assertEquals(Stored.Outcome.SAVED, f.save("", false));
		assertEquals("\n", read(blank));
	}

	@Test
	public void aFileThatIsNotTextIsNotOpened() throws IOException {
		FileSource nul = local("n.bin", "a\0b");
		IOException e = assertThrows(IOException.class, ()->Stored.read(nul));
		assertTrue(e.getMessage().contains("NUL"));
		File f = new File(dir, "latin.txt");
		Files.write(f.toPath(), new byte[] {'c', 'a', 'f', (byte)0xE9});
		e = assertThrows(IOException.class, ()->Stored.read(FileSource.of(f)));
		assertTrue(e.getMessage().contains("UTF-8"));
		e = assertThrows(IOException.class, ()->Stored.read(FileSource.of(dir)));
		assertTrue(e.getMessage().contains("directory"));
	}

	@Test
	public void aFileOverTheLimitIsNotOpened() throws IOException {
		FileSource big = local("big.txt", "0123456789");
		System.setProperty("parley.fsh.scribe.maxBytes", "5");
		try {
			IOException e = assertThrows(IOException.class, ()->Stored.read(big));
			assertTrue(e.getMessage().contains("too large"));
		} finally {
			System.clearProperty("parley.fsh.scribe.maxBytes");
		}
	}

	@Test
	public void aFileThatDoesNotExistIsMadeWhenSaved() throws IOException {
		FileSource f = local("new.txt", null);
		Stored s = Stored.read(f);
		assertFalse(s.existed());
		assertEquals("", s.text());
		assertEquals(Stored.Outcome.SAVED, s.save("made", false));
		assertEquals("made\n", read(f));
		// it is now a file that exists and was read
		assertEquals(Stored.Outcome.SAVED, s.save("made again", false));
		assertEquals("made again\n", read(f));
	}

	@Test
	public void aFileChangedSinceItWasReadIsNotWrittenOver() throws IOException {
		FileSource f = local("c.txt", "mine\n");
		Stored s = Stored.read(f);
		Files.write(new File(dir, "c.txt").toPath(), "theirs, and longer\n".getBytes(StandardCharsets.UTF_8));
		assertEquals(Stored.Outcome.CHANGED, s.save("mine, edited", false));
		assertEquals("theirs, and longer\n", read(f));
		assertEquals(Stored.Outcome.SAVED, s.save("mine, edited", true));
		assertEquals("mine, edited\n", read(f));
	}

	@Test
	public void aChangeOfTheSameSizeAndTimeIsFoundByItsContent() throws IOException {
		FileSource f = local("same.txt", "aaaa\n");
		Stored s = Stored.read(f);
		File file = new File(dir, "same.txt");
		long time = file.lastModified();
		Files.write(file.toPath(), "bbbb\n".getBytes(StandardCharsets.UTF_8));
		assertTrue(file.setLastModified(time));
		assertEquals(Stored.Outcome.CHANGED, s.save("mine", false));
	}

	@Test
	public void aFileRemovedOrMadeSinceItWasReadIsAChange() throws IOException {
		FileSource f = local("gone.txt", "x\n");
		Stored s = Stored.read(f);
		assertTrue(new File(dir, "gone.txt").delete());
		assertEquals(Stored.Outcome.CHANGED, s.save("y", false));
		assertFalse(f.exists());

		FileSource g = local("late.txt", null);
		Stored t = Stored.read(g);
		Files.write(new File(dir, "late.txt").toPath(), "someone else\n".getBytes(StandardCharsets.UTF_8));
		assertEquals(Stored.Outcome.CHANGED, t.save("y", false));
	}

	@Test
	public void aLockedFileIsNotSaved() throws IOException {
		FileSource f = local("l.txt", "x\n");
		Stored s = Stored.read(f);
		try (FileSourceLock lock = f.tryLock(false)) {
			assertNotNull(lock);
			assertEquals(Stored.Outcome.LOCKED, s.save("y", false));
		}
		assertEquals(Stored.Outcome.SAVED, s.save("y", false));
	}

	@Test
	public void savingLeavesNoTemporaryFileBehind() throws IOException {
		FileSource f = local("t.txt", "x\n");
		Stored s = Stored.read(f);
		assertEquals(Stored.Outcome.SAVED, s.save("y", false));
		assertArrayEquals(new String[] {"t.txt"}, dir.list());
	}

	@Test
	public void aFailedSaveThrowsAndLeavesNoTemporaryFile() throws IOException {
		MemoryFileSourceFactory factory = new MemoryFileSourceFactory();
		factory.connect();
		FileSource f = factory.createFileSource("/m.txt");
		try (OutputStream out = f.getOutputStream()) {
			out.write("x\n".getBytes(StandardCharsets.UTF_8));
		}
		Stored s = Stored.read(f);
		FileSource broken = TestFiles.failingWrites(f);
		Stored other = Stored.read(broken);
		assertThrows(IOException.class, ()->other.save("y", false));
		assertEquals("x\n", read(f));
		assertEquals(Stored.Outcome.SAVED, s.save("y", false));
	}
}
