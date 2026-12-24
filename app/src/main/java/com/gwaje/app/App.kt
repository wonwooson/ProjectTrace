package com.gwaje.app

import android.app.Application
import com.gwaje.app.data.Db
import com.gwaje.app.data.Repo
import java.io.File

class App : Application() {
    val repo: Repo by lazy {
        val backups = File(filesDir, "backups")
        val db = Db(this, backups)
        Repo({ db.writableDatabase }, backups, BuildConfig.VERSION_NAME)
    }

    override fun onCreate() {
        super.onCreate()
        WarningWorker.schedule(this)
    }
}
