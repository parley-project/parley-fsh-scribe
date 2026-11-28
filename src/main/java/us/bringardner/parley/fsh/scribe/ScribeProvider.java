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

import us.bringardner.fsh.NativeKeyboard;
import us.bringardner.fsh.ShellContext;
import us.bringardner.fsh.spi.BrowserProvider;
import us.bringardner.fsh.spi.EditRequest;
import us.bringardner.fsh.spi.EditorProvider;
import us.bringardner.parley.files.viewer.tui.lanterna.Tui;

/**
 * Scribe, for fsh's edit (edit --with scribe). It edits the file where it is, on whatever file
 * system it is, and saves it itself (see {@link Stored}). fsh lends it the terminal while it runs.
 */
public class ScribeProvider implements EditorProvider {

	@Override
	public String name() {
		return "scribe";
	}

	@Override
	public String description() {
		return "the full-screen editor that saves in place, with a check that the file has not changed";
	}

	@Override
	public boolean available(ShellContext ctx) {
		return BrowserProvider.onTerminal(ctx);
	}

	@Override
	public int edit(ShellContext ctx, EditRequest request) throws IOException {
		Stored stored = Stored.read(request.file);
		int[] status = {0};
		Session[] session = {null};
		Object user = new Object();
		NativeKeyboard.lendTerminal(user);
		View[] shown = {null};
		Runnable restoreSignals = SuspendGuard.install(()->{
			View v = shown[0];
			if( v != null ) {
				// Ctrl-Z reaches a Unix terminal as a signal, not a key: it is the key it stands for
				v.post(new com.googlecode.lanterna.input.KeyStroke('z', true, false));
			}
		});
		try {
			Tui.run(screen->{
				View view = new View(screen);
				// the terminal's own keys are taken after Lanterna has set the terminal up and given
				// back before it puts the terminal as it found it
				Runnable restoreTty = TtyKeys.take();
				try {
					view.acceptPosts();
					shown[0] = view;
					session[0] = new Session(stored, view);
					view.run(session[0]);
					status[0] = session[0].status();
				} finally {
					restoreTty.run();
				}
			});
		} finally {
			restoreSignals.run();
			NativeKeyboard.reclaimTerminal(user);
		}
		if( session[0] != null && session[0].recovery() != null ) {
			ctx.stderr.println("scribe: your text is kept in "+session[0].recovery());
		}
		return status[0];
	}
}
