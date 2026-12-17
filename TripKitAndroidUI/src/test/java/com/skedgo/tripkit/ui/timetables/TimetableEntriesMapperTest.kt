package com.skedgo.tripkit.ui.timetables

import android.graphics.Color
import com.google.gson.Gson
import com.skedgo.tripkit.data.database.DbFields
import com.skedgo.tripkit.routing.ServiceColor
import com.skedgo.tripkit.ui.model.TimetableEntry
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TimetableEntriesMapperTest {

    private val mapper = TimetableEntriesMapper(mockk(relaxed = true), Gson(), mockk(relaxed = true))

    @Test fun `stores the service text colour`() {
        val values = mapper.toContentValues(listOf(TimetableEntry().apply {
            serviceColor = ServiceColor(255, 255, 255)
            serviceTextColor = ServiceColor(0, 0, 0)
        })).single()
        assertEquals(Color.BLACK, values.getAsInteger(DbFields.SERVICE_TEXT_COLOR.name))
    }

    @Test fun `stores no service text colour when there is none`() {
        val values = mapper.toContentValues(listOf(TimetableEntry().apply {
            serviceColor = ServiceColor(255, 255, 255)
        })).single()
        assertFalse(values.containsKey(DbFields.SERVICE_TEXT_COLOR.name))
    }
}
