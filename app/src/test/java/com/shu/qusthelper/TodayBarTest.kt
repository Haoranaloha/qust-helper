package com.shu.qusthelper

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.QustTheme
import com.shu.qusthelper.compose.ScheduleRepo
import com.shu.qusthelper.compose.ScheduleScreen
import com.shu.qusthelper.compose.ScheduleUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 今日概览必须"翻到别的周也显示"，而且是一行小字（不再占一大块）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
class TodayBarTest {

    @get:Rule
    val rule = createComposeRule()

    private val course = Course(
        name = "化工原理A2", room = "3教202", teacher = "王晓红",
        weeksText = "1-18周", weeks = (1..18).toSet(), day = 1, fromJc = 1, toJc = 2
    )

    private var uiState by mutableStateOf(ScheduleUiState(week = 1, courses = emptyList(), hasData = true))

    private fun show(week: Int) {
        uiState = ScheduleUiState(week = week, courses = listOf(course), hasData = true)
        rule.setContent {
            QustTheme {
                ScheduleScreen(
                    state = uiState,
                    today = "10月28日 周三",
                    onWeekChange = { w -> uiState = uiState.copy(week = w) },
                    onRefresh = {},
                    onFreeRoom = {}
                )
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun todayBarShowsOnCurrentWeek() {
        show(ScheduleRepo.currentWeek())
        rule.onAllNodesWithText("今天", substring = true).onFirst().assertExists()
    }

    @Test
    fun todayBarAlsoShowsOnOtherWeeks() {
        // 故意翻到第 3 周（不是本周）
        show(if (ScheduleRepo.currentWeek() == 3) 4 else 3)
        rule.onAllNodesWithText("今天", substring = true).onFirst()
            .assertExists()
    }

    @Test
    fun todayBarShowsOnLastWeekToo() {
        show(18)
        rule.onAllNodesWithText("今天", substring = true).onFirst().assertExists()
    }
}
