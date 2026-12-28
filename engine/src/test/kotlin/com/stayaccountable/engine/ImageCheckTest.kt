package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageCheckTest {
    @Test fun aTallScreenIsCheckedAsATopAndABottomSquare() {
        assertEquals(listOf(Square(0, 0, 1080), Square(0, 1200, 1080)), ImageCheck.squares(1080, 2280))
    }

    @Test fun aWideScreenIsCheckedAsALeftAndARightSquare() {
        assertEquals(listOf(Square(0, 0, 1080), Square(840, 0, 1080)), ImageCheck.squares(1920, 1080))
    }

    @Test fun aNearlySquarePictureIsCheckedOnce() {
        assertEquals(listOf(Square(50, 0, 1000)), ImageCheck.squares(1100, 1000))
    }

    @Test fun onlyAConfidentExplicitScoreCounts() {
        assertTrue(ImageCheck.explicit(0.85f))
        assertFalse(ImageCheck.explicit(0.79f))
    }
}
