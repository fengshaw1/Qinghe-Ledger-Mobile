package cn.qinghe.ledger

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.lifecycle.ViewModelProvider
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

class TransferTest : ActivityFixture() {
    @Test fun legacyRoundTripAndDrillDown() {
        awaitText("账本还没有记录")
        val m = ui.runOnIdle { ViewModelProvider(ui.activity)[BookModel::class.java] }
        val resolver = shadowOf(ui.activity.contentResolver)
        val day = LocalDate.of(2024, 2, 29)
        val uri = Uri.parse("content://fixture/legacy.zip")
        resolver.registerInputStream(uri, File("../tests/fixtures/1.1.4.zip").inputStream())
        ui.runOnIdle { m.inspect(uri) }
        awaitText("确认导入")
        check(m.meta.count == 0L)
        tap("确认导入")
        awaitText("知道了")
        tap("知道了")
        waitForModel { m.meta.count == 2L }
        ui.runOnIdle { check(m.meta.tags.values.any { it.name == "旧版测试" }) }
        ui.runOnIdle { m.navigate(Tab.CALENDAR); m.date(day) }
        awaitText("−2千")
        awaitText("+2千")
        shot("leap")
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
        ui.onNodeWithText("−1,999.99").performScrollTo().performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithContentDescription("账单图片").fetchSemanticsNodes().isNotEmpty() }
        icon("账单图片")
        awaitText("1 / 1")
        icon("关闭预览")
        ui.onNodeWithText("标签").assertDoesNotExist()
        ui.onNodeWithText("#旧版测试").assertDoesNotExist()
        tap("保存")
        waitForModel { !m.busy && m.draft == null }
        ui.runOnIdle {
            val tag = m.meta.tags.values.first { it.name == "旧版测试" }
            BookDb(ui.activity).use { db ->
                val count = db.query("SELECT count(*) n FROM relations WHERE tag=?", tag.id).getJSONObject(0).getInt("n")
                check(count == 2) { "Legacy tag relations were lost after editing: $count" }
            }
        }
        ui.runOnIdle { m.navigate(Tab.STATS); m.range(month(day)) }
        awaitText("支出热力图")
        ui.onNodeWithText("1 笔支出 · 查看明细").performScrollTo().performClick()
        awaitText("−1,999.99")
        ui.onNodeWithText("+1,999.99").assertDoesNotExist()
        icon("返回统计")
        awaitText("支出热力图")
        ui.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(3)
        ui.onNodeWithText("标签统计").assertDoesNotExist()
        ui.onNodeWithText("#旧版测试").assertDoesNotExist()
        ui.runOnIdle { m.navigate(Tab.BOOK) }
        icon("筛选")
        ui.onNodeWithText("标签").assertDoesNotExist()
        ui.onNodeWithText("支出 · ⭐ 同名分类").assertExists()
        ui.onNodeWithText("收入 · ⭐ 同名分类").performScrollTo().performClick()
        tap("查看账单")
        awaitText("共 1 笔账单")
        awaitText("+1,999.99")
        val out = ByteArrayOutputStream()
        resolver.registerOutputStream(uri, out)
        ui.runOnIdle { m.export(uri, true) }
        awaitText("知道了")
        tap("知道了")
        check(out.size() > 1000)
        resolver.registerInputStream(uri, out.toByteArray().inputStream())
        ui.runOnIdle { m.inspect(uri) }
        awaitText("导入预览")
        check(m.preview?.getInt("skipped") == 2 && m.preview?.getInt("newPhotos") == 0)
        ui.onNodeWithText("将新增 0 笔，跳过 2 笔重复账单。新增 0 个分类。").assertExists()
        ui.onAllNodesWithText("个标签", substring = true).assertCountEquals(0)
        tap("知道了")
        ui.runOnIdle {
            val a = ui.activity
            check(a.packageName == "cn.qinghe.ledger.v2preview")
            check(ExchangeProvider.uri(a, File(a.cacheDir,"Qinghe-1.csv")).authority == a.packageName + ".exchange")
            for (op in listOf("photo", "archive", "export", "import")) {
                a.action(op)
                val intent = shadowOf(a).nextStartedActivity
                check(intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false))
            }
        }
    }
}