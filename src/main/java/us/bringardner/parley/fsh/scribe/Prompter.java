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

/** How a {@link Session} asks the person something, on whatever screen there is. */
public interface Prompter {

	/**
	 * Ask for a line of text.
	 * @param label what is asked
	 * @param initial what is there to start with
	 * @return what the person typed, or null if they gave up (Esc)
	 */
	String ask(String label, String initial);

	/**
	 * Ask for one of a few keys.
	 * @param message what is asked, with the keys in it
	 * @param keys the letters that answer, lower case
	 * @return one of the letters, or 0 if they gave up (Esc)
	 */
	char choose(String message, String keys);
}
