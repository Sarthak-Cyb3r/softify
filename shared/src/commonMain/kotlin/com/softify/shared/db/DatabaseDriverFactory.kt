package com.softify.shared.db

import app.cash.sqldelight.db.SqlDriver

expect fun createDatabaseDriver(inMemory: Boolean = false): SqlDriver
