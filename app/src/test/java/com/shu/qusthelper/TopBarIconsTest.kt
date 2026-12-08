package com.shu.qusthelper

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithText
import com.shu.qusthelper.compose.Course
import com.shu.qusthelper.compose.ScheduleScreen
import com.shu.qusthelper.compose.ScheduleUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 顶栏的七个入口必须在，且点了能回调（用户要求：右上角点一下就进）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
class TopBarIconsTest {

    @get:Rule
    val rule = createComposeRule()

    private fun course() = Course(
        name = "传递过程原理", room = "3教201", teacher = "高飞", weeksText = "1-16",
        weeks = (1..16).toSet(), day = 3, fromJc = 1, toJc = 2
    )

    @Test
    fun allTopIconsExist() {
        rule.setContent {
            ScheduleScreen(
                state = ScheduleUiState(week = 10, courses = listOf(course()), hasData = true),
                today = "11月12日 周三",
                onWeekChange = {},
                onRefresh = {},
                onFreeRoom = {}
            )
        }
        // 空教室是单独的按钮；其它都在「更多」菜单里
        rule.onNodeWithText("空教室").assertIsDisplayed()
        rule.onNodeWithContentDescription("刷新").assertIsDisplayed()
        rule.onNodeWithContentDescription("更多").assertIsDisplayed()
    }

    @Test
    fun tappingTopIconsFiresCallbacks() {
        var academic = 0; var calendar = 0; var todo = 0; var notice = 0; var settings = 0
        rule.setContent {
            ScheduleScreen(
                state = ScheduleUiState(week = 10, courses = listOf(course()), hasData = true),
                today = "11月12日 周三",
                onWeekChange = {},
                onRefresh = {},
                onFreeRoom = {},
                onOpenAcademic = { academic++ },
                onOpenCalendar = { calendar++ },
                onTodo = { todo++ },
                onNotice = { notice++ },
                onSettings = { settings++ }
            )
        }
        rule.onNodeWithContentDescription("更多").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("成绩 / 考试").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("更多").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("校历").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("更多").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("待办 / 日程").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("更多").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("官网 / 通知").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("更多").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("设置").performClick()
        rule.waitForIdle()
        assert(academic == 1 && calendar == 1 && todo == 1 && notice == 1 && settings == 1) {
            "回调次数不对：academic=$academic calendar=$calendar todo=$todo notice=$notice settings=$settings"
        }
    }
}
