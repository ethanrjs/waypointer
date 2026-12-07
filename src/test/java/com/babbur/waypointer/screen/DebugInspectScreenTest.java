package com.babbur.waypointer.screen;

import com.babbur.waypointer.debug.DebugReportClipboard;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DebugInspectScreenTest {

    @Test
    void copyResultsDescribeShortenedAndFailedCopiesWithTheSavedPath() {
        assertNull(DebugInspectScreen.copyResultToast(
                new DebugReportClipboard.Result(DebugReportClipboard.Status.COPIED, null, null, null)));
        String display = "waypointer-reports/report-20261201-153012.txt";
        Path saved = Path.of(display).toAbsolutePath();
        assertToast(new DebugReportClipboard.Result(DebugReportClipboard.Status.COPIED_SHORTENED, saved, display, null),
                "waypointer.screen.debug.copy_toast.shortened.title",
                "waypointer.screen.debug.copy_toast.shortened.saved", display);
        assertToast(new DebugReportClipboard.Result(DebugReportClipboard.Status.COPIED_SHORTENED, null, null, null),
                "waypointer.screen.debug.copy_toast.shortened.title",
                "waypointer.screen.debug.copy_toast.shortened.unsaved");
        assertToast(new DebugReportClipboard.Result(DebugReportClipboard.Status.FAILED, saved, display,
                        new OutOfMemoryError("Out of stack space.")),
                "waypointer.screen.debug.copy_toast.failed.title",
                "waypointer.screen.debug.copy_toast.failed.saved", display);
        assertToast(new DebugReportClipboard.Result(DebugReportClipboard.Status.FAILED, null, null, null),
                "waypointer.screen.debug.copy_toast.failed.title",
                "waypointer.screen.debug.copy_toast.failed.unsaved");
    }

    private static void assertToast(DebugReportClipboard.Result result, String titleKey, String bodyKey,
                                    Object... bodyArgs) {
        Component[] toast = DebugInspectScreen.copyResultToast(result);
        assertEquals(2, toast.length);
        assertEquals(titleKey, ((TranslatableContents) toast[0].getContents()).getKey());
        TranslatableContents body = (TranslatableContents) toast[1].getContents();
        assertEquals(bodyKey, body.getKey());
        assertArrayEquals(bodyArgs, body.getArgs());
    }
}
