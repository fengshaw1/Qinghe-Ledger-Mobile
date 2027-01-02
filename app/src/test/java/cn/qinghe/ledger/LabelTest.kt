package cn.qinghe.ledger

import androidx.compose.ui.test.*
import androidx.lifecycle.ViewModelProvider
import org.junit.Test

class LabelTest : ActivityFixture() {
    @Test fun themeAndScene() {
        awaitText("账本还没有记录")
        val m = ui.runOnIdle { ViewModelProvider(ui.activity)[BookModel::class.java] }
        tap("我的")
        ui.onNodeWithText("分类管理").assertExists()
        ui.onNodeWithText("标签管理").assertDoesNotExist()
        ui.onNodeWithText("深色").performScrollTo().performClick()
        ui.onNodeWithContentDescription("紫藤").performScrollTo().performClick()
        ui.onNodeWithText("卡片背景").performScrollTo().performClick()
        shot("scene-picker")
        ui.onNodeWithContentDescription("卡片背景：星河").performScrollTo().performClick()
        ui.runOnIdle { check(m.mode == "dark" && m.color == "violet" && m.scene == "starry") }
        shot("theme")
    }
}
