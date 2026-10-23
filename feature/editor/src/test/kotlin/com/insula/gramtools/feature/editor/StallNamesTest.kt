package com.insula.gramtools.feature.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StallNamesTest {
    @Test
    fun namesTheHandlerAndTheTask() {
        assertEquals(
            "Handler/DispatchedContinuation",
            StallNames.of("<<<<< Finished to Handler (android.os.Handler) {3c4d5e} kotlinx.coroutines.DispatchedContinuation@1a2b3c"),
        )
        assertEquals("ActivityThread\$H", StallNames.of("<<<<< Finished to Handler (android.app.ActivityThread\$H) {9f} null"))
    }

    @Test
    fun drawingFramesAreLeftOut() {
        assertNull(StallNames.of("<<<<< Finished to Handler (android.view.Choreographer\$FrameHandler) {1} android.view.Choreographer\$FrameDisplayEventReceiver@7: 0"))
    }
}
