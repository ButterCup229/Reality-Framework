package com.reality.common.script.javascript.internal;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WindowsProcessLauncherTest {
    @Test void quotesSpacesEmptyAndTrailingBackslashes() {
        assertEquals("\"\"",WindowsProcessLauncher.quote(""));
        assertEquals('"'+"C:\\Program Files\\Java"+"\\\\"+'"',WindowsProcessLauncher.quote("C:\\Program Files\\Java\\"));
        assertEquals("\"a\\\"b\"",WindowsProcessLauncher.quote("a\"b"));
    }
}
