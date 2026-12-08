package com.shu.qusthelper

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shu.qusthelper.compose.ElectricityLedger
import com.shu.qusthelper.compose.ElectricityUnit
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ElectricityLedgerTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val ledger get() = ElectricityLedger(context)

    @Before fun clear() {
        context.getSharedPreferences("manual_electricity", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun recordsPersistAndCompareOnlyWithinTheirOwnUnit() {
        assertTrue(ledger.record(ElectricityUnit.YUAN, "12.30", 1000))
        assertTrue(ledger.record(ElectricityUnit.KWH, "50", 2000))
        assertTrue(ledger.record(ElectricityUnit.YUAN, "5.20", 3000))
        assertEquals(listOf("5.20", "12.30"), ledger.history(ElectricityUnit.YUAN).map { it.value.toPlainString() })
        assertEquals("-7.10", ledger.change(ElectricityUnit.YUAN)?.toPlainString())
        assertNull(ledger.change(ElectricityUnit.KWH))
    }

    @Test fun thresholdIsUnitSpecificAndUsesLatestRemainingBalance() {
        assertTrue(ledger.setThreshold(ElectricityUnit.YUAN, "5.20"))
        assertTrue(ledger.setThreshold(ElectricityUnit.KWH, "1"))
        assertFalse(ledger.isLow(ElectricityUnit.YUAN))
        ledger.record(ElectricityUnit.YUAN, "5.2", 1000)
        ledger.record(ElectricityUnit.KWH, "2", 2000)
        assertTrue(ledger.isLow(ElectricityUnit.YUAN))
        assertFalse(ledger.isLow(ElectricityUnit.KWH))
        assertTrue(ledger.setThreshold(ElectricityUnit.YUAN, ""))
        assertFalse(ledger.isLow(ElectricityUnit.YUAN))
    }

    @Test fun rejectsInvalidNumbersAndCanUndoLatestEntry() {
        for (input in listOf("", "1e3", "NaN", "4元", "2.1234")) assertFalse(ledger.record(ElectricityUnit.YUAN, input, 1000))
        assertFalse(ledger.setThreshold(ElectricityUnit.KWH, "-1"))
        assertTrue(ledger.record(ElectricityUnit.YUAN, "-1", 1000))
        ledger.deleteLatest(ElectricityUnit.YUAN)
        assertTrue(ledger.history(ElectricityUnit.YUAN).isEmpty())
    }
}
