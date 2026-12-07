package ru.screenqr.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class SafeLinkTest {
    @Test public void permitsNormalAttendanceLink() {
        assertTrue(SafeLink.isAllowed("https://example.edu/attendance?qr=synthetic-token"));
        assertTrue(SafeLink.isAllowed("HTTP://example.org:8080/a"));
    }
    @Test public void rejectsNonBrowserActionsAndMalformedAddresses() {
        for (String text : new String[]{"javascript:alert(1)", "intent://example", "file:///etc/passwd",
                "https://user:secret@example.org/", "https://", "https://example.org\n.evil.test/",
                "https://example.org/a b", "https://example.org:99999/", "//example.org", "hello", ""})
            assertFalse(text, SafeLink.isAllowed(text));
        assertFalse(SafeLink.isAllowed(null));
    }
}
