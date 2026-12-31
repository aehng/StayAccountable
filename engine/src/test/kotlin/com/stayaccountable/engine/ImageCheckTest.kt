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

    @Test fun aFaintPictureCountsOnlyWhenTheScreensWordsSupportIt() {
        assertNull(ImageCheck.severity(0.49f, Sensitivity.HIGH, supported = false))
        assertEquals(5, ImageCheck.severity(0.49f, Sensitivity.HIGH, supported = true))
        assertNull(ImageCheck.severity(0.49f, Sensitivity.LOW, supported = true))
    }

    @Test fun aSurePictureNeedsNoWords() {
        assertEquals(9, ImageCheck.severity(0.9f, Sensitivity.HIGH, supported = false))
        assertEquals(9, ImageCheck.severity(0.95f, Sensitivity.LOW, supported = false))
    }

    @Test fun affectionWordsDoNotSupportAPictureButSwimwearDoes() {
        assert(!ImageCheck.supports(listOf("romance", "kiss", "flirt")))
        assert(!ImageCheck.supports(emptyList()))
        assert(ImageCheck.supports(listOf("romance", "bikini")))
    }

    @Test fun onlyWhatTheSecondModelConfirmsIsSure() {
        assertEquals(0.9f, ImageCheck.agreed(0.77f, 0.8f))
        assertEquals(0.95f, ImageCheck.agreed(0.95f, 0.8f))
        assertEquals(0.89f, ImageCheck.agreed(0.95f, 0.6f))
        assertEquals(0.6f, ImageCheck.agreed(0.6f, 0.1f))
        assertEquals(0.3f, ImageCheck.agreed(0.3f, null))
    }

    @Test fun wordsForClothesExplainAPictureUnlessAStrongWordIsThereToo() {
        assertEquals(true, ImageCheck.clothes(listOf(Word("bra", 5), Word("sexy", 4))))
        assertEquals(false, ImageCheck.clothes(listOf(Word("panties", 5), Word("blowjob", 9))))
        assertEquals(false, ImageCheck.clothes(listOf(Word("sexy", 4))))
        assertEquals(5, ImageCheck.severity(ImageCheck.faint(0.95f), Sensitivity.HIGH))
    }

    @Test fun theSecondModelIsAskedOnlyAboutASuspiciousPicture() {
        assertEquals(true, ImageCheck.suspicious(0.5f))
        assertEquals(false, ImageCheck.suspicious(0.49f))
    }
}
