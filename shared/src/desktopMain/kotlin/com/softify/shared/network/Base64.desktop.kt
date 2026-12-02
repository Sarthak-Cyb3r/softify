package com.softify.shared.network

import java.util.Base64

actual fun decodeBase64Utf8(b64: String): String =
    runCatching {
        String(Base64.getDecoder().decode(b64.trim()), Charsets.UTF_8)
    }.getOrDefault("")
