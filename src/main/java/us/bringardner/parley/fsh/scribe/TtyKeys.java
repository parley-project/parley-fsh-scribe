package us.bringardner.parley.fsh.scribe;

import java.io.IOException;

/**
 * Takes the keys the terminal keeps for itself (Ctrl-S, Ctrl-Q, Ctrl-C, Ctrl-Z, Ctrl-Y, Ctrl-V...)
 * so they reach Scribe as keys, and puts the terminal back as it was.
 */
class TtyKeys {

	protected TtyKeys() {
	}

	/** @return what puts the terminal back; does nothing where stty or a terminal is not there */
	static Runnable take() {
		String saved = stty("-g");
		if( saved == null || saved.isEmpty() ) {
			return ()->{};
		}
		stty("-isig -ixon -iexten");
		return ()->stty(saved);
	}

	private static String stty(String args) {
		try {
			Process p = new ProcessBuilder("sh", "-c", "stty "+args+" < /dev/tty").redirectErrorStream(true).start();
			String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
			return p.waitFor() == 0 ? out : null;
		} catch( IOException e ) {
			return null;
		} catch( InterruptedException e ) {
			Thread.currentThread().interrupt();
			return null;
		}
	}
}
