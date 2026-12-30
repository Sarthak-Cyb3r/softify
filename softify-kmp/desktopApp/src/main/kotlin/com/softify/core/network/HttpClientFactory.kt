package com.softify.core.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

object HttpClientFactory {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun create(): HttpClient = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(this@HttpClientFactory.json)
        }
        install(HttpTimeout) {
            connectTimeoutMillis = 6_000
            requestTimeoutMillis = 10_000
            socketTimeoutMillis = 10_000
        }
    }
}
