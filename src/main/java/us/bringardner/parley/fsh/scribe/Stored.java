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
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.lock.FileSourceLock;

/**
 * A file as it was read, and the way to save it again. It works on a {@link FileSource}, so the
 * file can be on any connected file system. The rules of saving:
 * <ol>
 * <li>The file is locked for the moment of saving (not while it is being edited).</li>
 * <li>Under the lock it is checked against what was read: if its time, size or content differ, or it
 * was made or removed, nothing is written and the caller is told ({@link Outcome#CHANGED}).</li>
 * <li>Where the file system replaces a file in one step, the new text is written to a hidden file next
 * to it and renamed over it, so a failure never leaves a half-written file. Otherwise it is written in
 * place.</li>
 * </ol>
 */
public class Stored {

	/** the biggest file Scribe opens, unless -Dparley.fsh.scribe.maxBytes says otherwise */
	public static final long DEFAULT_MAX_BYTES = 16L*1024*1024;

	public enum Outcome {
		SAVED,
		/** the file is not what was read: someone changed, made or removed it */
		CHANGED,
		/** another process holds a lock on it */
		LOCKED
	}

	private static final byte[] BOM = {(byte)0xEF, (byte)0xBB, (byte)0xBF};

	private final FileSource file;
	/** the file existed when it was read */
	private boolean existed;
	private long time;
	private long length;
	private byte[] hash;
	private boolean crlf;
	private boolean endsWithNewline = true;
	private boolean bom;
	/** what was read was nothing but line breaks, as the one blank line of a file that is just a line break */
	private boolean hadLineBreaks;
	private String text = "";

	private Stored(FileSource file) {
		this.file = file;
	}

	/**
	 * A file to be written over, whatever is in it now: nothing of it is read. Save it with force.
	 */
	public static Stored replacing(FileSource file) {
		return new Stored(file);
	}

	public static long maxBytes() {
		return Long.getLong("parley.fsh.scribe.maxBytes", DEFAULT_MAX_BYTES);
	}

	/**
	 * Read a file. A file that doesn't exist reads as empty, and is made when it is saved.
	 * @throws IOException if it can't be read, is a directory, is bigger than {@link #maxBytes()}, or
	 * is not text (it holds a NUL, or is not UTF-8): Scribe does not edit what it would damage
	 */
	public static Stored read(FileSource file) throws IOException {
		Stored ret = new Stored(file);
		ret.existed = file.exists();
		if( !ret.existed ) {
			return ret;
		}
		if( file.isDirectory() ) {
			throw new IOException("is a directory");
		}
		long max = maxBytes();
		long size = file.contentLength();
		if( size > max ) {
			throw new IOException("too large to edit here ("+size+" bytes; the limit is "+max+")");
		}
		byte[] data;
		try (InputStream in = file.getInputStream()) {
			data = in.readNBytes((int)max+1);
		}
		if( data.length > max ) {
			throw new IOException("too large to edit here (more than "+max+" bytes)");
		}
		ret.time = file.contentLastModified();
		ret.length = data.length;
		ret.hash = digest(data);
		ret.decode(data);
		return ret;
	}

	private void decode(byte[] data) throws IOException {
		int from = 0;
		if( data.length >= 3 && Arrays.equals(Arrays.copyOf(data, 3), BOM) ) {
			bom = true;
			from = 3;
		}
		for(int i = from; i < data.length; i++) {
			if( data[i] == 0 ) {
				throw new IOException("is not a text file (it holds a NUL byte)");
			}
		}
		String s;
		try {
			s = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
					.onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(ByteBuffer.wrap(data, from, data.length-from)).toString();
		} catch( CharacterCodingException e ) {
			throw new IOException("is not UTF-8 text");
		}
		int both = 0;
		int lone = 0;
		for(int i = s.indexOf('\n'); i >= 0; i = s.indexOf('\n', i+1)) {
			if( i > 0 && s.charAt(i-1) == '\r' ) {
				both++;
			} else {
				lone++;
			}
		}
		crlf = both > lone;
		if( crlf ) {
			s = s.replace("\r\n", "\n");
		}
		endsWithNewline = s.isEmpty() || s.endsWith("\n");
		hadLineBreaks = s.equals("\n");
		// the last line break ends the last line; it does not start another
		text = endsWithNewline && !s.isEmpty() ? s.substring(0, s.length()-1) : s;
	}

	/** the text, with \n between lines and no line break at the end */
	public String text() {
		return text;
	}

	public boolean existed() {
		return existed;
	}

	public FileSource file() {
		return file;
	}

	/** how lines end in the file: "\r\n" or "\n" */
	public String lineEnding() {
		return crlf ? "\r\n" : "\n";
	}

	/** The bytes that save the document: its line endings, final line break and byte order mark as they were. */
	byte[] encode(String doc) {
		String s;
		if( doc.isEmpty() ) {
			// an empty text is an empty file, unless the file was one blank line
			s = hadLineBreaks ? "\n" : "";
		} else {
			s = endsWithNewline ? doc+"\n" : doc;
		}
		if( crlf ) {
			s = s.replace("\n", "\r\n");
		}
		byte[] body = s.getBytes(StandardCharsets.UTF_8);
		if( !bom ) {
			return body;
		}
		byte[] ret = new byte[BOM.length+body.length];
		System.arraycopy(BOM, 0, ret, 0, BOM.length);
		System.arraycopy(body, 0, ret, BOM.length, body.length);
		return ret;
	}

	/**
	 * Save the document.
	 * @param doc the text, with \n between lines
	 * @param force save even though the file has changed since it was read
	 * @throws IOException if it could not be written; the file is then as it was, if the file system replaces in one step
	 */
	public Outcome save(String doc, boolean force) throws IOException {
		byte[] data = encode(doc);
		FileSourceLock lock = null;
		if( file.exists() ) {
			try {
				lock = file.tryLock(false);
			} catch( java.nio.channels.OverlappingFileLockException e ) {
				return Outcome.LOCKED;
			}
			if( lock == null ) {
				return Outcome.LOCKED;
			}
		}
		try {
			if( !force && changed() ) {
				return Outcome.CHANGED;
			}
			write(data);
			time = file.contentLastModified();
			length = data.length;
			hash = digest(data);
			existed = true;
			return Outcome.SAVED;
		} finally {
			if( lock != null ) {
				try {
					lock.release();
				} catch( IOException e ) {
					// the file is saved: a lock that can't be released is not a reason to say it wasn't
				}
			}
		}
	}

	/** the file is not what was read: made, removed, or different in time or size (or, with both the same, in content) */
	private boolean changed() throws IOException {
		if( file.exists() != existed ) {
			return true;
		}
		if( !existed ) {
			return false;
		}
		if( file.contentLastModified() != time || file.contentLength() != length ) {
			return true;
		}
		// a file system that keeps time to the second can hide a quick change: look at the content when it is small
		if( length <= 1024*1024 ) {
			try (InputStream in = file.getInputStream()) {
				return !MessageDigest.isEqual(hash, digest(in.readAllBytes()));
			}
		}
		return false;
	}

	private void write(byte[] data) throws IOException {
		FileSource parent = file.getParentFile();
		if( existed && file.exists() && parent != null && file.getCapabilities().atomicReplace() ) {
			FileSource temp = parent.getChild("."+file.getName()+".scribe-"+Long.toHexString(System.nanoTime()));
			boolean done = false;
			try {
				try (OutputStream out = temp.getOutputStream()) {
					out.write(data);
				}
				copyAccess(file, temp);
				done = temp.renameTo(file, true);
				if( !done ) {
					throw new IOException("could not replace "+file.getName());
				}
			} finally {
				if( !done ) {
					temp.delete();
				}
			}
			return;
		}
		try (OutputStream out = file.getOutputStream()) {
			out.write(data);
		}
	}

	/** the new file gets the old one's permissions, as far as the file system can say and set them */
	private static void copyAccess(FileSource from, FileSource to) {
		try {
			to.setOwnerReadable(from.canOwnerRead());
			to.setOwnerWritable(from.canOwnerWrite());
			to.setOwnerExecutable(from.canOwnerExecute());
			to.setGroupReadable(from.canGroupRead());
			to.setGroupWritable(from.canGroupWrite());
			to.setGroupExecutable(from.canGroupExecute());
			to.setOtherReadable(from.canOtherRead());
			to.setOtherWritable(from.canOtherWrite());
			to.setOtherExecutable(from.canOtherExecute());
		} catch( IOException | RuntimeException e ) {
			// a file system with no permissions to copy
		}
	}

	private static byte[] digest(byte[] data) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(data);
		} catch( NoSuchAlgorithmException e ) {
			throw new IllegalStateException(e);
		}
	}
}
