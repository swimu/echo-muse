package jp.nuits.echomuse.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class StandbyContextRotationTest {
    @Test fun selectsTheAppropriatePairAtEachTimeBoundary() {
        verifyPair(6, StandbyContext.CHECKLIST, StandbyContext.TEMPERATURE)
        verifyPair(10, StandbyContext.TEMPERATURE, StandbyContext.PREP_NOTE)
        verifyPair(18, StandbyContext.PREP_NOTE, StandbyContext.TEMPERATURE)
        verifyPair(23, StandbyContext.TEMPERATURE, StandbyContext.PREP_NOTE)
        verifyPair(0, StandbyContext.TEMPERATURE, StandbyContext.PREP_NOTE)
        verifyPair(5, StandbyContext.TEMPERATURE, StandbyContext.PREP_NOTE)
    }

    @Test fun returnsToPrimaryWhenHomeBecomesVisibleOrTimeBandChanges() {
        val slides = StandbyContextRotation()
        slides.content(9, true, null, false, 1)
        assertEquals(StandbyContext.TEMPERATURE, slides.content(9, true, null, false, 25_001))
        slides.content(9, false, null, false, 26_000)
        assertEquals(StandbyContext.CHECKLIST, slides.content(9, true, null, false, 90_000))
        assertEquals(StandbyContext.TEMPERATURE, slides.content(10, true, null, false, 91_000))
        assertEquals(StandbyContext.PREP_NOTE, slides.content(10, true, null, false, 116_000))
    }

    @Test fun manualAdvanceRestartsTheTimerAndShowsPreparationAfter23() {
        val slides = StandbyContextRotation()
        slides.content(12, true, null, false, 1)
        assertEquals(StandbyContext.PREP_NOTE, slides.nextContent)
        slides.advance(6_000)
        assertEquals(StandbyContext.PREP_NOTE, slides.content(12, true, null, false, 6_000))
        assertEquals(StandbyContext.TEMPERATURE, slides.nextContent)
        assertEquals(StandbyContext.PREP_NOTE, slides.content(12, true, null, false, 25_001))
        assertEquals(StandbyContext.TEMPERATURE, slides.content(12, true, null, false, 31_000))
        slides.content(23, true, null, false, 32_000)
        slides.advance(33_000)
        assertEquals(StandbyContext.PREP_NOTE, slides.content(23, true, null, false, 33_000))
    }

    private fun verifyPair(hour: Int, primary: StandbyContext, secondary: StandbyContext) {
        val slides = StandbyContextRotation()
        assertEquals(primary, slides.content(hour, true, null, false, 1))
        assertEquals(primary, slides.content(hour, true, null, false, 25_000))
        assertEquals(secondary, slides.content(hour, true, null, false, 25_001))
        assertEquals(primary, slides.content(hour, true, null, false, 50_001))
    }
}
