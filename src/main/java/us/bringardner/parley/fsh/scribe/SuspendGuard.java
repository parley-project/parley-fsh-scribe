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

import us.bringardner.fsh.signal.OsSignals;
import us.bringardner.fsh.signal.OsSignals.Sig;

/**
 * Makes Ctrl-Z undo, and keeps it from putting Scribe in the background. On a Unix terminal the key is not a key
 * Scribe reads: the terminal turns it into SIGTSTP, and fsh answers that by stopping the running
 * job, which for an editor inside fsh's own process only moves it out of the foreground while it
 * goes on running and reading the keyboard. While Scribe has the terminal the signal is taken and
 * turned into the key it stands for, undo (as F3 is); fsh's own handler is put back when Scribe ends.
 */
public class SuspendGuard {

	protected SuspendGuard() {
	}

	/**
	 * @param onSuspend what to do when the key is typed (called on the signal's thread)
	 * @return what puts back the handler that was there; does nothing where there is no such
	 * signal (Windows)
	 */
	public static Runnable install(Runnable onSuspend) {
		try {
			Sig tstp = Sig.of("TSTP");
			OsSignals.Disposition old = OsSignals.install(tstp, s->onSuspend.run());
			return ()->OsSignals.restore(tstp, old);
		} catch( IllegalArgumentException | UnsupportedOperationException | LinkageError e ) {
			return ()->{};
		}
	}
}
