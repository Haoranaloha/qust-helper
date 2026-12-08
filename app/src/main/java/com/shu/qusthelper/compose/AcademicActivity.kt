package com.shu.qusthelper.compose

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel

/** 成绩 / 考试安排页 */
class AcademicActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            QustTheme {
                val vm: AcademicViewModel = viewModel()
                AcademicScreen(
                    state = vm.ui,
                    onBack = { finish() },
                    onRefresh = { vm.refresh() },
                    onDoneDismiss = { vm.clearDone() }
                )
            }
        }
    }
}
