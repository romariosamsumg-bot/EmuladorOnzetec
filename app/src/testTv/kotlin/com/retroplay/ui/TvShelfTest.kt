package com.retroplay.ui

import com.retroplay.feature.home.shelfDistance
import org.junit.Test

class TvShelfTest {
    @Test fun movesEvenWhenVisible() {
        check(shelfDistance(240f, 160f, 800f, 48f) == 192f)
        check(shelfDistance(12f, 160f, 800f, 48f) == -36f)
    }
    @Test fun settlesAtAnchor() {
        for (offset in listOf(47.6f, 48f, 48.4f)) check(shelfDistance(offset, 160f, 800f, 48f) == 0f)
    }
    @Test fun oversizeAlignsStart() { check(shelfDistance(80f, 980f, 800f, 48f) == 80f) }
}
