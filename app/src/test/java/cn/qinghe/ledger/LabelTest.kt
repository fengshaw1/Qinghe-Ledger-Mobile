package cn.qinghe.ledger

import androidx.compose.ui.test.*
import androidx.lifecycle.ViewModelProvider
import org.junit.Test

class LabelTest : ActivityFixture() {
    @Test fun manageTagsAndTheme() {
        awaitText("账本还没有记录")
        val m = ui.runOnIdle { ViewModelProvider(ui.activity)[BookModel::class.java] }
        tap("我的")
        tap("标签管理")
        icon("新建标签")
        ui.onNodeWithText("标签名称").performTextInput("周末")
        ui.onNodeWithText("搜索表情，如咖啡、地铁").performTextInput("地铁")
        awaitText("🚇")
        tap("🚇")
        tap("保存")
        awaitText("周末")
        check(m.meta.tags.values.single().emoji == "🚇")
        tap("周末")
        tap("删除")
        tap("确认删除")
        awaitText("还没有标签，可以用它标记旅行、家庭等开销。")
        icon("返回")
        ui.onNodeWithText("深色").performScrollTo().performClick()
        ui.onNodeWithContentDescription("紫藤").performScrollTo().performClick()
        ui.onNodeWithText("卡片背景").performScrollTo().performClick()
        shot("scene-picker")
        ui.onNodeWithContentDescription("卡片背景：星河").performScrollTo().performClick()
        ui.runOnIdle { check(m.mode == "dark" && m.color == "violet" && m.scene == "starry") }
        shot("theme")
    }
}