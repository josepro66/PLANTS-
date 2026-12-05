package com.relojv45.app

import android.app.Application
import com.relojv45.app.data.HistoryStore
import com.relojv45.app.data.Prefs
import com.relojv45.app.watch.WatchManager

class RelojApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        HistoryStore.init(this)
        WatchManager.init(this)
    }
}
