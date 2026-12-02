package com.softify.shared.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

val SoftifyJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = true
}

expect fun createPlatformHttpClient(
    block: HttpClientConfig<*>.() -> Unit = {},
): HttpClient

fun createSoftifyHttpClient(): HttpClient = createPlatformHttpClient {
    install(ContentNegotiation) {
        json(SoftifyJson)
    }
}
