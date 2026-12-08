package com.shu.qusthelper.compose

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class TodoDueNoticeTest {
    @Test fun selectsUnfinishedDueTodosWithValidDatesOnly() {
        val today = LocalDate.of(2026, 12, 6)
        val todos = listOf(
            TodoStore.Todo("a", "已过期", "2026-12-05", false),
            TodoStore.Todo("b", "今天", "2026-12-06", false),
            TodoStore.Todo("c", "明天", "2026-12-07", false),
            TodoStore.Todo("d", "完成", "2026-12-06", true),
            TodoStore.Todo("e", "坏日期", "2026-02-30", false),
            TodoStore.Todo("f", "无日期", "", false)
        )
        assertEquals(listOf("a", "b"), TodoDueNotice.pending(todos, today).map { it.id })
    }
}
