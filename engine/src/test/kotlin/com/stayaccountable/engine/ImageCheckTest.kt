package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test fun theMostSensitiveLevelFlagsFaintScores() {
        assertEquals(5, ImageCheck.severity(0.2f, Sensitivity.HIGH))
        assertEquals(9, ImageCheck.severity(0.9f, Sensitivity.HIGH))
        assertNull(ImageCheck.severity(0.19f, Sensitivity.HIGH))
    }

    @Test fun theMiddleLevelStartsAtPointThree() {
        assertEquals(5, ImageCheck.severity(0.3f, Sensitivity.MEDIUM))
        assertNull(ImageCheck.severity(0.29f, Sensitivity.MEDIUM))
    }

    @Test fun theLeastSensitiveLevelFlagsOnlyConfidentScores() {
        assertEquals(9, ImageCheck.severity(0.9f, Sensitivity.LOW))
        assertNull(ImageCheck.severity(0.89f, Sensitivity.LOW))
    }

    @Test fun anUnsetOrUnknownLevelIsTheMostSensitive() {
        assertEquals(Sensitivity.HIGH, Sensitivity.of(null))
        assertEquals(Sensitivity.HIGH, Sensitivity.of("nonsense"))
        assertEquals(Sensitivity.MEDIUM, Sensitivity.of("medium"))
        assertEquals(Sensitivity.LOW, Sensitivity.of("low"))
    }
}
