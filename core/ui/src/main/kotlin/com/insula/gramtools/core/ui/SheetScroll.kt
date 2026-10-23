package com.insula.gramtools.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity

/**
 * For a scrolling list inside a bottom sheet: swipes and flings the list can't use (it's at its top
 * or end) stop here instead of dragging the sheet, so the sheet doesn't jump while scrolling.
 * The sheet still closes from its handle, the back arrow or the back gesture.
 */
@Composable
fun Modifier.keepSheetStill(): Modifier {
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = available
            override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available
        }
    }
    return nestedScroll(connection)
}
