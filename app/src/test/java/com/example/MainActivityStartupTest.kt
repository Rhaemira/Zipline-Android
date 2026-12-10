package com.example

import android.appwidget.AppWidgetManager
import android.content.Context
import android.widget.RemoteViews
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.example.data.ZipAccent
import com.example.model.GridPoint
import com.example.model.ZipPuzzle
import com.example.notifications.ZipLiveActivityController
import com.example.viewmodel.ZipGameUiState
import com.example.viewmodel.ZipSessionPhase
import com.example.widget.DailyZipWidgetProvider
import com.example.widget.QuickPlayWidgetProvider
import com.example.widget.StatsArenaWidgetProvider
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityStartupTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivityLaunchesAndRendersBoard() {
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.mainClock.advanceTimeBy(100)
        composeTestRule.onNodeWithTag("puzzle_board").assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_board_menu_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_shortcut_card").assertIsDisplayed()
    }

    @Test
    fun launcherIconsAndWidgetResourcesInflateCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertNotNull(ContextCompat.getDrawable(context, R.mipmap.ic_launcher))
        assertNotNull(ContextCompat.getDrawable(context, R.mipmap.ic_launcher_round))
        assertNotNull(ContextCompat.getDrawable(context, R.drawable.ic_stat_zipline))
        assertNotNull(ContextCompat.getDrawable(context, R.drawable.ic_widget_mini_grid))
        assertNotNull(ContextCompat.getDrawable(context, R.drawable.ic_widget_flame))

        val manager = AppWidgetManager.getInstance(context)
        val shadowManager = Shadows.shadowOf(manager)
        val dailyId = shadowManager.createWidget(DailyZipWidgetProvider::class.java, R.layout.widget_daily_zip)
        val quickId = shadowManager.createWidget(QuickPlayWidgetProvider::class.java, R.layout.widget_quick_play)
        val arenaId = shadowManager.createWidget(StatsArenaWidgetProvider::class.java, R.layout.widget_stats_arena)

        DailyZipWidgetProvider.updateWidget(context, manager, dailyId)
        QuickPlayWidgetProvider.updateWidget(context, manager, quickId)
        StatsArenaWidgetProvider.updateWidget(context, manager, arenaId)
        com.example.data.ZipWidgetBridge.notifyWidgets(context)

        val layouts = listOf(
            R.layout.widget_daily_zip,
            R.layout.widget_quick_play,
            R.layout.widget_stats_arena
        )
        for (layout in layouts) {
            val rv = RemoteViews(context.packageName, layout)
            assertNotNull(rv.apply(context, null))
        }
    }

    @Test
    fun liveActivityUpdatesDoNotCrash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val puzzle = ZipPuzzle(
            size = 4,
            checkpoints = mapOf(1 to GridPoint(0, 0), 2 to GridPoint(3, 3)),
            solution = emptyList(),
            seed = 1UL
        )
        val state = ZipGameUiState(
            puzzle = puzzle,
            path = listOf(GridPoint(0, 0), GridPoint(0, 1)),
            nextCheckpoint = 2,
            phase = ZipSessionPhase.PLAYING,
            elapsedSeconds = 12.0
        )
        ZipLiveActivityController.update(
            context = context,
            state = state,
            accent = ZipAccent.VIOLET,
            liveActivityEnabled = true,
            isAppInForeground = true
        )
        ZipLiveActivityController.update(
            context = context,
            state = state,
            accent = ZipAccent.VIOLET,
            liveActivityEnabled = true,
            isAppInForeground = false
        )
        ZipLiveActivityController.clear(context)
    }
}
