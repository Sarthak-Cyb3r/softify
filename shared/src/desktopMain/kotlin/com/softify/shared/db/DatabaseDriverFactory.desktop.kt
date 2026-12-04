package com.softify.shared.db

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File

actual fun createDatabaseDriver(inMemory: Boolean): SqlDriver {
    val url = if (inMemory) {
        JdbcSqliteDriver.IN_MEMORY
    } else {
        val dir = File(System.getProperty("user.home"), ".softify")
        dir.mkdirs()
        "jdbc:sqlite:${File(dir, "softify.db").absolutePath}"
    }
    val driver = JdbcSqliteDriver(url)
    runCatching { SoftifyDatabase.Schema.create(driver) }
    ensureUpgradeTables(driver)
    return driver
}
