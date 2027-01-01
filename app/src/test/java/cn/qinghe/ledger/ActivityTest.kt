package cn.qinghe.ledger

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w360dp-h740dp")
abstract class ActivityFixture {
    @get:Rule(order = 0) val fresh = object : org.junit.rules.ExternalResource() {
        override fun before() {
            val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            BookDb(app).use { db ->
                db.execute("DELETE FROM bills")
                check(Ledger(db).meta().getInt("count") == 0)
            }
            app.getSharedPreferences("view", 0).edit().clear().commit()
        }
    }

    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    protected fun waitForModel(condition: () -> Boolean) {
        ui.waitUntil(10000) { ui.waitForIdle(); condition() }
    }
    protected fun awaitText(s: String) {
        try {
            ui.waitUntil(10000) { ui.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("Missing $s in " + ui.onRoot().printToString(), e)
        }
    }
    protected fun tap(s: String) { ui.onNodeWithText(s).performClick() }
    protected fun icon(s: String) { ui.onNodeWithContentDescription(s).performClick() }
    protected fun shot(name: String) {
        ui.runOnIdle {
            val root = ui.activity.window.decorView
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            val out = File("build/native-ui/$name.png")
            out.parentFile?.mkdirs()
            out.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
    }

}

class LaunchTest : ActivityFixture() {
    @Test fun firstLaunchAndEntry() {
        awaitText("账本还没有记录")
        shot("empty")
        icon("记一笔")
        tap("交通")
        listOf("1","2",".","3","4").forEach(::tap)
        ui.onNodeWithText("12.34").assertExists()
        shot("entry")
        tap("保存")
        awaitText("−12.34")
        shot("home")
        tap("日历")
        awaitText("−12.34")
        shot("calendar")
        tap("统计")
        awaitText("支出热力图")
        shot("stats")
        ui.onNodeWithText("交通").performScrollTo()
        ui.waitForIdle()
        tap("交通")
        awaitText("−12.34")
        icon("返回统计")
        awaitText("支出热力图")
        tap("我的")
        ui.onNodeWithText("本地账本 · 共 1 笔").assertExists()
        shot("settings")
        tap("连接电脑")
        awaitText("扫描电脑二维码")
        tap("粘贴配对码")
        ui.onNodeWithText("核对电脑").assertIsNotEnabled()
    }

}

class NarrowTest : ActivityFixture() {
    @Test @Config(qualifiers = "zh-rCN-w320dp-h568dp-night")
    fun narrowDarkAndEdit() {
        awaitText("账本还没有记录")
        icon("记一笔")
        tap("收入")
        tap("1")
        tap("00")
        shot("small")
        tap("添加备注")
        ui.onNode(hasSetTextAction()).performTextInput("测试收入")
        val bottom = ui.runOnIdle {
            val window = checkNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog().window)
            val root = window.decorView
            val keyboard = 242
            val insets = android.view.WindowInsets.Builder()
                .setInsets(android.view.WindowInsets.Type.ime(), android.graphics.Insets.of(0,0,0,keyboard))
                .setVisible(android.view.WindowInsets.Type.ime(), true)
                .setInsets(android.view.WindowInsets.Type.systemBars(), android.graphics.Insets.of(0,24,0,48))
                .build()
            root.dispatchApplyWindowInsets(insets)
            root.height - keyboard
        }
        ui.waitForIdle()
        val button = ui.onNodeWithText("完成").assertIsDisplayed().fetchSemanticsNode()
        check(button.boundsInWindow.bottom <= bottom) { "Keyboard covers action at ${button.boundsInWindow.bottom} ($bottom)" }
        tap("完成")
        tap("保存")
        awaitText("+100.00")
        icon("搜索备注")
        ui.onNode(hasSetTextAction()).performTextInput("收入")
        tap("搜索")
        awaitText("共 1 笔账单")
        tap("+100.00")
        tap("清空")
        tap("7")
        tap("保存")
        awaitText("+7.00")
        tap("+7.00")
        icon("删除账单")
        tap("删除")
        awaitText("撤销")
        tap("撤销")
        awaitText("+7.00")
        icon("清除筛选")
        icon("显示或隐藏金额")
        ui.onNodeWithText("+7.00").assertDoesNotExist()
    }

}

class DraftTest : ActivityFixture() {
    @Test fun expressionEntry() {
        val m = ui.runOnIdle { ViewModelProvider(ui.activity)[BookModel::class.java] }
        waitForModel { m.ready }
        ui.runOnIdle {
            m.discard()
            m.start()
            listOf("1","0","+","2","−","2",".","5").forEach(m::key)
            check(m.draft?.amount == "10+2−2.5")
        }
        awaitText("10+2−2.5")
        awaitText("= 9.50")
        shot("expression")
        ui.runOnIdle { m.key("保存") }
        waitForModel { m.page?.rows?.singleOrNull()?.amount == "9.50" }
    }

    @Test fun immediateEntryAndDraftReplay() {
        awaitText("账本还没有记录")
        val m = ui.runOnIdle { ViewModelProvider(ui.activity)[BookModel::class.java] }
        val now = LocalDate.now()
        val past = now.minusDays(40)
        val pending = ui.runOnIdle {
            m.updateDate(now.minusDays(1))
            m.start()
            check(m.today == now && m.draft?.day == now)
            m.key("1")
            m.updateDraft { it.copy(category = m.meta.choices(OUT).last().id) }
            listOf("2",".","3","4","5").forEach(m::key)
            val d = checkNotNull(m.draft)
            check(d.amount == "12.34" && d.category == m.meta.choices(OUT).last().id)
            m.updateDate(now.plusDays(1))
            check(m.draft == d)
            m.updateDate(now)
            m.rememberDraft()
            m.key("保存")
            m.key("保存")
            d
        }
        waitForModel { m.page?.rows?.singleOrNull()?.amount == "12.34" }
        BookDb(ui.activity).use { db ->
            val l = Ledger(db)
            val row = checkNotNull(m.page).rows.single()
            check(row.id == pending.draftId && l.pendingDraft(pending.json().toString(),m.meta) == null)
            val edit = row.copy(amount = "7.89")
            check(l.pendingDraft(edit.json().toString(),m.meta) == edit)
            l.call("delete", Ledger.obj("id", row.id))
            check(l.pendingDraft(edit.json().toString(),m.meta) == null)
            val new = pending.copy(draftId = Ledger.id())
            check(l.pendingDraft(new.json().toString(),m.meta) == new)
        }
        ui.runOnIdle {
            m.navigate(Tab.CALENDAR)
            m.date(past)
            m.updateDate(now.minusDays(1))
            m.start()
            check(m.draft?.day == past)
        }
    }

}

class PagingTest : ActivityFixture() {
    @Test fun pagingAndSelectionChanges() {
        awaitText("账本还没有记录")
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[BookModel::class.java] }
        val day = LocalDate.of(2024, 2, 29)
        val cat = model.meta.choices(OUT).first().id
        BookDb(ui.activity).use { db ->
            val ledger = Ledger(db)
            db.atomic {
                repeat(127) { ledger.save(Draft(day, OUT, cat, "0.01", "row$it").json()) }
                ledger.save(Draft(day.plusDays(1), OUT, cat, "5.00", "next").json())
            }
        }
        ui.runOnIdle { model.date(day); model.reload(true) }
        waitForModel { model.page?.rows?.size == 60 }
        ui.runOnIdle { model.more(); model.more() }
        waitForModel { model.page?.rows?.size == 120 }
        ui.runOnIdle {
            model.more()
            model.date(day.plusDays(1))
            model.filter(Filter(q = "next"))
        }
        waitForModel { model.page?.rows?.singleOrNull()?.note == "next" }
        ui.runOnIdle {
            check(!model.paging)
            model.navigate(Tab.CALENDAR)
            model.date(day)
        }
        waitForModel { model.page?.count == 127 }
        ui.runOnIdle { model.more() }
        waitForModel { model.page?.rows?.size == 120 }
        ui.runOnIdle { model.more() }
        waitForModel { model.page?.rows?.size == 127 }
        ui.runOnIdle {
            val p = checkNotNull(model.page)
            check(p.rows.map { it.id }.distinct().size == 127)
            check(p.rows.all { it.day == day })
            check(p.total.expense == 127L)
        }
    }
}
