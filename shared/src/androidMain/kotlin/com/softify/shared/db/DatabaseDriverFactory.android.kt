package com.softify.shared.db

import android.content.Context
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver

object AndroidDatabaseContext {
    @Volatile
    var appContext: Context? = null
}

actual fun createDatabaseDriver(inMemory: Boolean): SqlDriver {
    val ctx = checkNotNull(AndroidDatabaseContext.appContext) {
        "AndroidDatabaseContext.appContext must be initialized in MainActivity.onCreate"
    }
    return AndroidSqliteDriver(
        schema = SoftifyDatabase.Schema,
        context = ctx,
        name = if (inMemory) null else "softify.db",
    )
}
