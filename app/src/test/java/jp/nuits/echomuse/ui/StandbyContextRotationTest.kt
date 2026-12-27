package jp.nuits.echomuse.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class StandbyContextRotationTest {
    @Test fun selectsChecklistByDayAndPreparationFromEveningThroughEarlyMorning() {
        val context = StandbyContextRotation()
        for (hour in listOf(5, 11, 17)) {
            assertEquals(StandbyContext.CHECKLIST, context.content(hour, true, null))
        }
        for (hour in listOf(18, 23, 0, 4)) {
            assertEquals(StandbyContext.PREP_NOTE, context.content(hour, true, null))
        }
        assertEquals(StandbyContext.CHECKLIST, context.content(5, true, null))
    }

    @Test fun tapTogglesTheGraphAndContextChangesRestoreTheMemo() {
        val context = StandbyContextRotation()
        assertEquals(StandbyContext.CHECKLIST, context.content(11, true, null))
        assertEquals(StandbyContext.TEMPERATURE, context.nextContent)
        context.advance()
        assertEquals(StandbyContext.TEMPERATURE, context.content(11, true, null))
        assertEquals(StandbyContext.CHECKLIST, context.nextContent)
        context.advance()
        assertEquals(StandbyContext.CHECKLIST, context.content(11, true, null))
        context.advance()
        assertEquals(StandbyContext.PREP_NOTE, context.content(18, true, null))
        context.advance()
        assertEquals(StandbyContext.TEMPERATURE, context.content(18, true, null))
        assertEquals(StandbyContext.PREP_NOTE, context.nextContent)
        context.content(18, false, null)
        assertEquals(StandbyContext.PREP_NOTE, context.content(18, true, null))
    }
}
