package com.shu.qusthelper

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.QustTheme
import com.shu.qusthelper.compose.ScheduleScreen
import com.shu.qusthelper.compose.ScheduleUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 课表页交互：左右滑动真的能切周、周次条能点到指定周。
 * 状态必须提到组合外面——在 setContent 里改 state 会造成无限重组，waitForIdle 直接超时。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
class ScheduleSwipeTest {

    @get:Rule
    val rule = createComposeRule()

    private val course = Course(
        name = "化工原理A2", room = "3教202", teacher = "王晓红",
        weeksText = "1-16周", weeks = (1..16).toSet(), day = 2, fromJc = 1, toJc = 2
    )

    private var week by mutableStateOf(9)
    private var uiState by mutableStateOf(ScheduleUiState(week = 9, courses = emptyList(), hasData = true))

    private fun show(initialWeek: Int = 9) {
        week = initialWeek
        uiState = ScheduleUiState(week = initialWeek, courses = listOf(course), hasData = true)
        rule.setContent {
            QustTheme {
                ScheduleScreen(
                    state = uiState,
                    today = "10月28日",
                    onWeekChange = { w ->
                        week = w
                        uiState = uiState.copy(week = w)
                    },
                    onRefresh = {},
                    onFreeRoom = {}
                )
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun swipeLeftGoesToNextWeek() {
        show(9)
        rule.onNodeWithText("化工原理A2", substring = true).assertIsDisplayed()

        rule.onRoot().performTouchInput { swipeLeft() }
        rule.waitForIdle()

        assertEquals("左滑应该到第10周", 10, week)
    }

    @Test
    fun swipeRightGoesToPreviousWeek() {
        show(9)

        rule.onRoot().performTouchInput { swipeRight() }
        rule.waitForIdle()

        assertEquals("右滑应该回第8周", 8, week)
    }

    @Test
    fun tappingWeekChipSwitchesWeek() {
        show(9)

        rule.onNodeWithText("第11周").performClick()
        rule.waitForIdle()

        assertEquals(11, week)
    }
}
