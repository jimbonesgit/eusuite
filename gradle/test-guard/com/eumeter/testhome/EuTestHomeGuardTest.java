package com.eumeter.testhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.Test;

/**
 * A TEST NEVER SEES THE REAL HOME (docs/TESTS.md).
 *
 * The root build script gives every module's test JVM a home of its own under the module's build folder: user.home,
 * HOME, the XDG folders (config, data, state, cache, runtime), and no display and no session bus. This one class is
 * compiled into every module's tests (it lives in gradle/test-guard, not in a module) and fails the module's run if
 * any of that is the real one, so the rule is checked where it matters: inside the JVM the tests run in.
 *
 * It opens nothing in the real home: the real home's path is read from the account list (/etc/passwd) and only
 * compared.
 */
public class EuTestHomeGuardTest {

    private static File own(String property) {
        String v = System.getProperty(property);
        assertNotNull("no " + property + ": tests run through Gradle's test task, never on a person's settings", v);
        return new File(v);
    }

    /** The home the account really has, by the account list; null where there is no such list (not Linux). */
    private static String realHome() throws Exception {
        if (!Files.isReadable(Paths.get("/etc/passwd"))) return null;
        String user = System.getProperty("user.name");
        for (String line : Files.readAllLines(Paths.get("/etc/passwd"), StandardCharsets.UTF_8)) {
            String[] f = line.split(":");
            if (f.length >= 6 && f[0].equals(user)) return f[5];
        }
        return null;
    }

    private static boolean inside(File folder, File of) throws Exception {
        return folder.getCanonicalFile().toPath().startsWith(of.getCanonicalFile().toPath());
    }

    @Test
    public void theHomeIsTheTestsOwn() throws Exception {
        File home = own("eu.test.home");
        String path = home.getPath().replace('\\', '/');
        assertTrue("the test home is a build folder: " + path, path.contains("/build/eu-test/"));
        assertEquals("user.home", home.getPath(), System.getProperty("user.home"));
        assertEquals("HOME", home.getPath(), System.getenv("HOME"));
        String real = realHome();
        if (real != null) {
            assertFalse("user.home is the real home", new File(real).getCanonicalFile().equals(home.getCanonicalFile()));
            assertFalse("the real home is inside the test home", inside(new File(real), home));
        }
    }

    @Test
    public void everyXdgFolderIsTheTestsOwn() throws Exception {
        File home = own("eu.test.home");
        File run = own("eu.test.run");
        String real = realHome();
        String[][] folders = {
            {"XDG_CONFIG_HOME", ".config"}, {"XDG_DATA_HOME", ".local/share"},
            {"XDG_STATE_HOME", ".local/state"}, {"XDG_CACHE_HOME", ".cache"},
        };
        for (String[] f : folders) {
            String v = System.getenv(f[0]);
            assertNotNull(f[0] + " is not set for the tests", v);
            assertEquals(f[0], new File(home, f[1]).getPath(), v);
            if (real != null) assertFalse(f[0] + " is the real one", new File(real, f[1]).getCanonicalFile().equals(new File(v).getCanonicalFile()));
        }
        String runtime = System.getenv("XDG_RUNTIME_DIR");
        assertEquals("XDG_RUNTIME_DIR", run.getPath(), runtime);
        assertTrue("the socket folder is one made for this run: " + runtime, run.getParentFile().getName().equals("eu-test"));
        // the family socket would be <runtime>/eu/<app>.sock: where the running apps listen is the folder two above
        assertFalse("the socket folder is the session's own", new File(runtime, "bus").exists());
    }

    @Test
    public void thePersonsSessionIsNotReachable() {
        if ("1".equals(System.getProperty("eu.test.session"))) return;   // a probe run by hand, asked for by name
        assertNull("DISPLAY", System.getenv("DISPLAY"));
        assertNull("WAYLAND_DISPLAY", System.getenv("WAYLAND_DISPLAY"));
        assertNull("DBUS_SESSION_BUS_ADDRESS", System.getenv("DBUS_SESSION_BUS_ADDRESS"));
    }
}
