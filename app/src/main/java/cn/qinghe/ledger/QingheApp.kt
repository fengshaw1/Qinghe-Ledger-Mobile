package cn.qinghe.ledger

import android.app.Application

class QingheApp : Application() {
    @Volatile private var instance: DeskRuntime? = null

    internal val runtime: DeskRuntime
        get() = instance ?: synchronized(this) {
            instance ?: DeskRuntime(this).also { instance = it }
        }

    override fun onTerminate() {
        instance?.destroy()
        instance = null
        super.onTerminate()
    }
}