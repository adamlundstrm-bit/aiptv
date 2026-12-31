package se.aiptv.tv.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VodResumeTest {
    private val hour = 3_600_000L

    @Test fun resumesWhenStreamBreaksMidFilm() = assertTrue(shouldResumeVod(20 * 60_000L, 2 * hour, 0))
    @Test fun realEndIsNotResumed() = assertFalse(shouldResumeVod(2 * hour - 10_000, 2 * hour, 0))
    @Test fun unknownLengthIsNotResumed() = assertFalse(shouldResumeVod(20 * 60_000L, 0, 0))
    @Test fun failureRightAtStartIsNotResumed() = assertFalse(shouldResumeVod(1_000, 2 * hour, 0))
    @Test fun givesUpAfterAllTries() = assertFalse(shouldResumeVod(20 * 60_000L, 2 * hour, VOD_RESUME_DELAYS.size))
}

class RefusalTest {
    @Test fun refusalCodesStopRetries() {
        org.junit.Assert.assertTrue(isRefusal(403)); org.junit.Assert.assertTrue(isRefusal(429))
        org.junit.Assert.assertFalse(isRefusal(200)); org.junit.Assert.assertFalse(isRefusal(503)); org.junit.Assert.assertFalse(isRefusal(-1))
    }
}
