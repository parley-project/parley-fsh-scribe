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

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.FileSourceCapabilities;
import us.bringardner.parley.files.lock.LockScope;

/** Files for the tests. */
final class TestFiles {

	private TestFiles() {
	}

	/** a file whose output stream can't be opened (a full disk, a lost connection), and that writes in place */
	static FileSource failingWrites(FileSource target) {
		return (FileSource)java.lang.reflect.Proxy.newProxyInstance(FileSource.class.getClassLoader(),
				new Class<?>[] {FileSource.class}, (proxy, method, args)->{
					if( method.getName().equals("getOutputStream") ) {
						throw new IOException("the disk is on fire");
					}
					if( method.getName().equals("getCapabilities") ) {
						return FileSourceCapabilities.defaults(LockScope.PROCESS);
					}
					try {
						return method.invoke(target, args);
					} catch( java.lang.reflect.InvocationTargetException e ) {
						throw e.getCause();
					}
				});
	}
}
