package frb.axeron.manager.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoFramePlanTest {
    @Test fun boundsLandscapeAndRotatedVideosAtTheMiddle() {
        assertEquals(VideoFramePlan(3_000_000, 768, 432), VideoFramePlan.fromMetadata(6000, 1920, 1080, 0))
        assertEquals(VideoFramePlan(3_000_000, 432, 768), VideoFramePlan.fromMetadata(6000, 1920, 1080, 90))
        assertEquals(VideoFramePlan(500, 32, 64), VideoFramePlan.fromMetadata(1, 32, 64, 0))
    }

    @Test fun rejectsUnboundedOrMissingMetadata() {
        assertThrows(IllegalArgumentException::class.java) { VideoFramePlan.fromMetadata(1, 7680, 4320, 0) }
        assertThrows(IllegalArgumentException::class.java) { VideoFramePlan.fromMetadata(Long.MAX_VALUE, 640, 480, 0) }
        assertThrows(IllegalArgumentException::class.java) { VideoFramePlan.fromMetadata(1, 0, 480, 0) }
    }
}
