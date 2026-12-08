package com.shu.qusthelper

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.QustTheme
import com.shu.qusthelper.compose.ScheduleScreen
import com.shu.qusthelper.compose.ScheduleUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * 周次条的定位规则（用户明确要求）：
 *  1) 进来时当前周居中；
 *  2) 之后滑动课表，周次条不许再重排/重居中 —— 否则每翻一页闪一下。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
class WeekBarBehaviorTest {

    @get:Rule
    val rule = createComposeRule()

    private val course = Course(
        name = "化工原理A2", room = "3教202", teacher = "王晓红",
        weeksText = "1-16周", weeks = (1..16).toSet(), day = 2, fromJc = 1, toJc = 2
    )

    private var week by mutableStateOf(9)
    private var uiState by mutableStateOf(ScheduleUiState(week = 9, courses = emptyList(), hasData = true))

    private fun show(initialWeek: Int) {
        week = initialWeek
        uiState = ScheduleUiState(week = initialWeek, courses = listOf(course), hasData = true)
        rule.setContent {
            QustTheme {
                ScheduleScreen(
                    state = uiState,
                    today = "10月28日 周三",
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
    fun currentWeekIsCenteredOnEntry() {
        show(9)
        val b = rule.onNodeWithText("第9周").getUnclippedBoundsInRoot()
        val center = (b.left.value + b.right.value) / 2f
        // 屏幕宽 360dp，中线 180dp
        assertTrue("当前周没居中，中心在 ${center}dp", abs(center - 180f) < 8f)
    }

    @Test
    fun swipingScheduleDoesNotMoveWeekBar() {
        show(9)
        val before = rule.onNodeWithText("第10周").getUnclippedBoundsInRoot()

        rule.onRoot().performTouchInput { swipeLeft() }   // 第9周 → 第10周
        rule.waitForIdle()

        assertEquals("滑动后应切到第10周", 10, week)
        val after = rule.onNodeWithText("第10周").getUnclippedBoundsInRoot()
        assertEquals(
            "周次条不该跟着重排（会闪），第10周左边位置变了",
            before.left.value, after.left.value, 0.6f
        )
    }

    @Test
    fun swipingSeveralWeeksKeepsBarStableUntilEdge() {
        show(9)
        val before = rule.onNodeWithText("第10周").getUnclippedBoundsInRoot()

        // 连滑两次到第11周，仍在可视范围内（第7~11周），位置不该动
        rule.onRoot().performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onRoot().performTouchInput { swipeLeft() }
        rule.waitForIdle()

        assertEquals(11, week)
        val after = rule.onNodeWithText("第10周").getUnclippedBoundsInRoot()
        assertEquals(before.left.value, after.left.value, 0.6f)
    }
}
